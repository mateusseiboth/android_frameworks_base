/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.desktop.bluetooth

import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.hardware.BatteryState
import android.hardware.input.InputManager
import android.os.Handler
import android.util.Log
import android.view.InputDevice
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import java.util.Locale
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The battery of the connected Bluetooth devices, for the PC bars (#357). Bluetooth's own level
 * (the hands-free report and the LE Battery Service, through SettingsLib) comes first; a keyboard,
 * mouse or controller that only reports it through its HID descriptor has it from the input
 * system. Nothing listens while no bar shows them.
 */
@SysUISingleton
class BluetoothBatteryRepository
@Inject
constructor(
    private val bluetoothController: BluetoothController,
    private val localBluetoothManager: LocalBluetoothManager?,
    private val inputManager: InputManager,
    @Background private val bgHandler: Handler,
    @Background private val bgExecutor: Executor,
    @Background bgDispatcher: CoroutineDispatcher,
    @Application scope: CoroutineScope,
) {
    val devices: StateFlow<List<BluetoothBattery>> =
        conflatedCallbackFlow<Unit> {
                // BluetoothController already follows each device's attributes, the battery
                // level among them (ACTION_BATTERY_LEVEL_CHANGED refreshes the cached device).
                val bluetoothCallback =
                    object : BluetoothController.Callback {
                        override fun onBluetoothStateChange(enabled: Boolean) {
                            trySend(Unit)
                        }

                        override fun onBluetoothDevicesChanged() {
                            trySend(Unit)
                        }
                    }
                val inputWatcher =
                    InputBatteryWatcher(inputManager, bgHandler, bgExecutor) { trySend(Unit) }
                bluetoothController.addCallback(bluetoothCallback)
                inputWatcher.start()
                trySend(Unit)
                awaitClose {
                    bluetoothController.removeCallback(bluetoothCallback)
                    inputWatcher.stop()
                }
            }
            // Names, classes and levels are binder calls.
            .map { readDevices() }
            .distinctUntilChanged()
            .flowOn(bgDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(), emptyList())

    private fun readDevices(): List<BluetoothBattery> {
        val inputs = readInputBatteries()
        // The cached devices are read here rather than BluetoothController's connected list,
        // which it fills in the background after it has told its callbacks.
        val connected =
            localBluetoothManager?.cachedDeviceManager?.cachedDevicesCopy.orEmpty().filter {
                it.isConnected
            }
        val addresses = connected.map { it.address.normalized() }.toSet()
        val fromBluetooth =
            connected.mapNotNull { device -> device.toBattery(inputs[device.address.normalized()]) }
        val fromInputOnly =
            inputs.filterKeys { it !in addresses }.values.mapNotNull { it.toBattery() }
        return (fromBluetooth + fromInputOnly).sortedWith(compareBy({ it.kind }, { it.name }))
    }

    /** The Bluetooth input devices by address, a device's input nodes together. */
    private fun readInputBatteries(): Map<String, InputBattery> =
        inputManager.inputDeviceIds
            .asList()
            .mapNotNull { inputManager.getInputDevice(it) }
            .filter { it.isExternal && !it.isVirtual }
            .mapNotNull { device -> device.bluetoothAddress?.let { it.normalized() to device } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (address, nodes) ->
                InputBattery(
                    address = address,
                    name = nodes.first().name,
                    level = nodes.firstNotNullOfOrNull { it.batteryLevel() },
                    kind = kindOfInput(nodes),
                )
            }

    private fun CachedBluetoothDevice.toBattery(input: InputBattery?): BluetoothBattery? {
        // The lowest of a pair of hearing aids or earbuds, as the Bluetooth tile shows it.
        val level =
            minBatteryLevelWithMemberDevices.takeIf { it > BluetoothDevice.BATTERY_LEVEL_UNKNOWN }
                ?: input?.level
                ?: return null
        return BluetoothBattery(
            address = address.normalized(),
            name = name,
            level = level.coerceIn(0, 100),
            kind = kindOfClass(btClass) ?: input?.kind ?: kindOfProfiles(this),
        )
    }

    private fun InputBattery.toBattery(): BluetoothBattery? {
        val known = level ?: return null
        return BluetoothBattery(address, name, known, kind ?: BluetoothBatteryKind.Other)
    }

    private class InputBattery(
        val address: String,
        val name: String,
        val level: Int?,
        val kind: BluetoothBatteryKind?,
    )

    private companion object {
        const val TAG = "BluetoothBattery"

        // Minor classes of a peripheral that is neither a keyboard nor a pointer.
        const val PERIPHERAL_JOYSTICK = 0x0504
        const val PERIPHERAL_GAMEPAD = 0x0508

        fun String.normalized(): String = uppercase(Locale.ROOT)

        fun InputDevice.batteryLevel(): Int? {
            if (!hasBattery()) return null
            val state: BatteryState = batteryState
            // An unknown capacity is NaN. 0 counts as unknown too, as for a stylus (StylusManager).
            val capacity = state.capacity
            if (!state.isPresent || capacity.isNaN() || capacity <= 0f) return null
            return (capacity * 100).roundToInt().coerceIn(0, 100)
        }

        fun kindOfClass(btClass: BluetoothClass?): BluetoothBatteryKind? {
            if (btClass == null) return null
            if (btClass.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO) {
                return BluetoothBatteryKind.Headset
            }
            return when (btClass.deviceClass) {
                BluetoothClass.Device.PERIPHERAL_KEYBOARD,
                BluetoothClass.Device.PERIPHERAL_KEYBOARD_POINTING -> BluetoothBatteryKind.Keyboard
                BluetoothClass.Device.PERIPHERAL_POINTING -> BluetoothBatteryKind.Mouse
                PERIPHERAL_JOYSTICK,
                PERIPHERAL_GAMEPAD,
                BluetoothClass.Device.TOY_CONTROLLER,
                BluetoothClass.Device.TOY_GAME -> BluetoothBatteryKind.Gamepad
                else -> null
            }
        }

        // A mouse often has a keyboard node too (its extra buttons), so the keyboard is only a
        // guess from the input nodes when Bluetooth gives no class (LE devices).
        fun kindOfInput(nodes: List<InputDevice>): BluetoothBatteryKind? =
            when {
                nodes.any { it.isGamepad() } -> BluetoothBatteryKind.Gamepad
                nodes.any { it.isFullKeyboard } -> BluetoothBatteryKind.Keyboard
                nodes.any { it.isPointer() } -> BluetoothBatteryKind.Mouse
                else -> null
            }

        fun InputDevice.isGamepad(): Boolean =
            supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                supportsSource(InputDevice.SOURCE_JOYSTICK)

        fun InputDevice.isPointer(): Boolean =
            supportsSource(InputDevice.SOURCE_MOUSE) ||
                supportsSource(InputDevice.SOURCE_TOUCHPAD)

        // LE Audio earbuds and hearing aids often have no class of device.
        fun kindOfProfiles(device: CachedBluetoothDevice): BluetoothBatteryKind =
            if (
                device.isConnectedA2dpDevice ||
                    device.isConnectedHfpDevice ||
                    device.isConnectedLeAudioDevice ||
                    device.isConnectedHearingAidDevice
            ) {
                BluetoothBatteryKind.Headset
            } else {
                BluetoothBatteryKind.Other
            }
    }

    /**
     * Calls [onChange] when an input device comes, goes or changes, and when the battery of one
     * connected over Bluetooth changes. The battery is only watched on devices that have one: the
     * input system polls those.
     */
    private class InputBatteryWatcher(
        private val inputManager: InputManager,
        private val handler: Handler,
        private val executor: Executor,
        private val onChange: () -> Unit,
    ) : InputManager.InputDeviceListener, InputManager.InputDeviceBatteryListener {
        // Only used on the handler's thread.
        private val watched = mutableSetOf<Int>()

        fun start() {
            inputManager.registerInputDeviceListener(this, handler)
            handler.post { inputManager.inputDeviceIds.forEach { watch(it) } }
        }

        fun stop() {
            inputManager.unregisterInputDeviceListener(this)
            handler.post {
                watched.forEach { unwatch(it) }
                watched.clear()
            }
        }

        override fun onInputDeviceAdded(deviceId: Int) {
            watch(deviceId)
            onChange()
        }

        override fun onInputDeviceChanged(deviceId: Int) {
            watch(deviceId)
            onChange()
        }

        override fun onInputDeviceRemoved(deviceId: Int) {
            if (watched.remove(deviceId)) unwatch(deviceId)
            onChange()
        }

        override fun onBatteryStateChanged(
            deviceId: Int,
            eventTimeMillis: Long,
            batteryState: BatteryState,
        ) {
            onChange()
        }

        private fun watch(deviceId: Int) {
            if (deviceId in watched) return
            val device = inputManager.getInputDevice(deviceId) ?: return
            if (!device.isExternal || device.isVirtual || !device.hasBattery()) return
            if (device.bluetoothAddress == null) return
            try {
                inputManager.addInputDeviceBatteryListener(deviceId, executor, this)
                watched += deviceId
            } catch (e: SecurityException) {
                Log.e(TAG, "No battery listener for input device $deviceId", e)
            }
        }

        private fun unwatch(deviceId: Int) {
            try {
                inputManager.removeInputDeviceBatteryListener(deviceId, this)
            } catch (e: SecurityException) {
                Log.e(TAG, "Could not remove the battery listener of input device $deviceId", e)
            }
        }
    }
}
