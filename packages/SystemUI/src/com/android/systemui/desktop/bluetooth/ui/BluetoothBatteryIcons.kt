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

package com.android.systemui.desktop.bluetooth.ui

import android.content.Context
import android.graphics.RectF
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.Utils
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.desktop.bluetooth.BluetoothBattery
import com.android.systemui.desktop.bluetooth.BluetoothBatteryKind
import com.android.systemui.desktop.tray.ui.findAnchor
import com.android.systemui.desktop.tray.ui.rememberTooltip
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.battery.data.repository.BatteryRepository
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryColors
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryLayout
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import kotlinx.coroutines.flow.StateFlow

/** More devices than this and only the lowest ones show, then "+N" for the rest. */
private const val MAX_SHOWN = 3

/** The device's battery next to its glyph, smaller than the computer's own battery. */
private const val MINI_BATTERY_SCALE = 0.75f

/**
 * The connected Bluetooth devices that report their battery (#357), in the status icons' pill of
 * every bar layout: a glyph for what the device is, then its level in a small battery drawn like
 * the computer's. Each one is emitted straight into the caller's row, so it takes the spacing the
 * status icons next to it have. Nothing while no device reports a level.
 */
@Composable
fun BluetoothBatteryIcons(devices: StateFlow<List<BluetoothBattery>>?, tint: Color) {
    if (devices == null) return
    val all by devices.collectAsStateWithLifecycle()
    if (all.isEmpty()) return
    val shown = remember(all) { all.shownInBar() }
    shown.forEach { device -> key(device.address) { DeviceBattery(device = device, tint = tint) } }
    if (shown.size < all.size) {
        MoreDevices(hidden = all - shown.toSet(), tint = tint)
    }
}

/** The lowest [MAX_SHOWN] devices, in the bar's order: the ones that may need a charge stay. */
private fun List<BluetoothBattery>.shownInBar(): List<BluetoothBattery> {
    if (size <= MAX_SHOWN) return this
    val lowest = sortedBy { it.level }.take(MAX_SHOWN).toSet()
    return filter { it in lowest }
}

@Composable
private fun DeviceBattery(device: BluetoothBattery, tint: Color) {
    val description = device.describe(LocalContext.current)
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.barTooltip(description).semantics { contentDescription = description },
    ) {
        StatusBarIcon(
            icon = Icon.Resource(resId = device.kind.glyph, contentDescription = null),
            tint = tint,
        )
        MiniBattery(level = device.level, isLow = device.isLow, tint = tint)
    }
}

/** "+N", with the hidden devices and their levels in its tooltip. */
@Composable
private fun MoreDevices(hidden: List<BluetoothBattery>, tint: Color) {
    val context = LocalContext.current
    val description = hidden.joinToString(separator = "\n") { it.describe(context) }
    Text(
        text = "+${hidden.size}",
        color = tint,
        style = MaterialTheme.typography.labelLargeEmphasized,
        maxLines = 1,
        modifier = Modifier.barTooltip(description).semantics { contentDescription = description },
    )
}

/**
 * The level in the battery shape of the status bar: the bar's light or dark battery colors as the
 * icons around it are light or dark, and the color of a low battery at [BluetoothBattery.LOW_LEVEL]
 * or less.
 */
@Composable
private fun MiniBattery(level: Int, isLow: Boolean, tint: Color) {
    val height =
        with(LocalDensity.current) {
            BatteryViewModel.getStatusBarBatteryHeight(LocalContext.current).toDp()
        } * MINI_BATTERY_SCALE
    val colors = batteryColors(isOnDark = tint.luminance() > 0.5f, isLow = isLow)
    BatteryLayout(
        attribution = null,
        iconStyleProvider = { BatteryRepository.ICON_STYLE_DEFAULT },
        levelProvider = { level },
        showLevelProvider = { false },
        isFullProvider = { level >= 100 },
        glyphsProvider = { emptyList() },
        colorsProvider = { colors },
        modifier = Modifier.height(height).wrapContentWidth(),
    )
}

private fun batteryColors(isOnDark: Boolean, isLow: Boolean): BatteryColors =
    when {
        isOnDark && isLow -> BatteryColors.DarkTheme.Error
        isOnDark -> BatteryColors.DarkTheme.Default
        isLow -> BatteryColors.LightTheme.Error
        else -> BatteryColors.LightTheme.Default
    }

private fun BluetoothBattery.describe(context: Context): String =
    context.getString(
        R.string.accessibility_bluetooth_device_battery,
        name,
        Utils.formatPercentage(level),
    )

private val BluetoothBatteryKind.glyph: Int
    get() =
        when (this) {
            BluetoothBatteryKind.Headset -> R.drawable.ic_headset
            BluetoothBatteryKind.Keyboard -> R.drawable.stat_sys_bt_keyboard
            BluetoothBatteryKind.Mouse -> R.drawable.stat_sys_bt_mouse
            BluetoothBatteryKind.Gamepad -> R.drawable.stat_sys_bt_gamepad
            BluetoothBatteryKind.Other -> R.drawable.stat_sys_data_bluetooth_connected
        }

/**
 * Shows [text] in the Linux tray's tooltip while the mouse rests here. The pill these sit in opens
 * the quick settings on a click, so a press hides it until the mouse leaves: it would cover the
 * panel opening over the same spot.
 */
@Composable
private fun Modifier.barTooltip(text: String): Modifier {
    val view = LocalView.current
    val boundsInWindow = remember { RectF() }
    var isHovered by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    rememberTooltip(text, isHovered && !isPressed) { findAnchor(view, boundsInWindow) }
    return onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            boundsInWindow.set(bounds.left, bounds.top, bounds.right, bounds.bottom)
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    // Only watched, never consumed: the pill takes the click.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Enter,
                        PointerEventType.Move ->
                            isHovered = event.changes.firstOrNull()?.type == PointerType.Mouse
                        PointerEventType.Press -> isPressed = true
                        PointerEventType.Exit -> {
                            isHovered = false
                            isPressed = false
                        }
                    }
                }
            }
        }
}
