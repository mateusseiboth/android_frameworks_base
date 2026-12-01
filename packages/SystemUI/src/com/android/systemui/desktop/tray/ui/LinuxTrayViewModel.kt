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

package com.android.systemui.desktop.tray.ui

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.desktop.tray.LinuxTrayAction
import com.android.systemui.desktop.tray.LinuxTrayItem
import com.android.systemui.desktop.tray.LinuxTrayMenuEntry
import com.android.systemui.desktop.tray.LinuxTrayRepository
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

/** The tray icons of the Linux apps for the status bars. Main thread only. */
@SysUISingleton
class LinuxTrayViewModel
@Inject
constructor(
    private val repository: LinuxTrayRepository,
    private val popups: LinuxTrayPopups,
) {
    val items: StateFlow<List<LinuxTrayItem>> = repository.items

    fun onClicked(item: LinuxTrayItem, anchor: LinuxTrayAnchor) {
        if (item.opensMenu) return openMenu(item, anchor)
        repository.send(item.id, LinuxTrayAction.Activate)
    }

    /** Without a menu of its own here, the app is asked to show one. */
    fun onSecondaryClicked(item: LinuxTrayItem, anchor: LinuxTrayAnchor) {
        if (item.menu.isNotEmpty()) return openMenu(item, anchor)
        repository.send(item.id, LinuxTrayAction.ContextMenu)
    }

    fun onMiddleClicked(item: LinuxTrayItem) {
        repository.send(item.id, LinuxTrayAction.SecondaryActivate)
    }

    /** Notches of the wheel, positive down and to the right. */
    fun onScrolled(item: LinuxTrayItem, notchesX: Float, notchesY: Float) {
        sendScroll(item, LinuxTrayAction.ScrollVertical, notchesY)
        sendScroll(item, LinuxTrayAction.ScrollHorizontal, notchesX)
    }

    fun onOverflowClicked(anchor: LinuxTrayAnchor) {
        popups.show(anchor) { dismiss ->
            LinuxTrayOverflow(tray = this, anchor = anchor, onDismiss = dismiss)
        }
    }

    fun onMenuEntryClicked(item: LinuxTrayItem, entry: LinuxTrayMenuEntry) {
        repository.send(item.id, LinuxTrayAction.MenuClicked, entry.id)
    }

    // The app may update the menu when it opens: the popup follows the items.
    private fun openMenu(item: LinuxTrayItem, anchor: LinuxTrayAnchor) {
        repository.send(item.id, LinuxTrayAction.MenuOpened)
        popups.show(anchor) { dismiss ->
            LinuxTrayMenu(tray = this, itemId = item.id, onDismiss = dismiss)
        }
    }

    // StatusNotifierItem's Scroll follows Qt: 120 per notch, positive up and to the left.
    private fun sendScroll(item: LinuxTrayItem, action: LinuxTrayAction, notches: Float) {
        val delta = (-notches * WHEEL_NOTCH).roundToInt().coerceIn(-MAX_SCROLL, MAX_SCROLL)
        if (delta == 0) return
        repository.send(item.id, action, delta)
    }

    private companion object {
        const val WHEEL_NOTCH = 120
        const val MAX_SCROLL = 1200
    }
}
