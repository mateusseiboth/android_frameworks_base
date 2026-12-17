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

/**
 * A connected Bluetooth device that reports its battery: [level] is a percentage, 0 to 100. Devices
 * whose level is unknown are not listed at all.
 */
data class BluetoothBattery(
    /** The device's Bluetooth address, upper case: one entry per device. */
    val address: String,
    val name: String,
    val level: Int,
    val kind: BluetoothBatteryKind,
) {
    /** At [LOW_LEVEL] or less the level takes the color of a low battery. */
    val isLow: Boolean
        get() = level <= LOW_LEVEL

    companion object {
        const val LOW_LEVEL = 15
    }
}

/** What a device is, for the glyph next to its battery. In the order the bar shows them. */
enum class BluetoothBatteryKind {
    Headset,
    Keyboard,
    Mouse,
    Gamepad,
    Other,
}
