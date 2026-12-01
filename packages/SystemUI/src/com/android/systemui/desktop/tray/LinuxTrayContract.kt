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

package com.android.systemui.desktop.tray

import android.content.ComponentName

/**
 * How SystemUI talks to PcWayland's TrayService, by Messenger. A copy of PcWayland's TrayContract:
 * change both together.
 */
internal object LinuxTrayContract {
    private const val PACKAGE = "org.lineageos.pcwayland"
    val SERVICE = ComponentName(PACKAGE, "$PACKAGE.TrayService")

    /** To the service: replyTo gets [MSG_ITEMS] now and after every change. */
    const val MSG_REGISTER = 1
    const val MSG_UNREGISTER = 2

    /** To the service: arg1 the item's id, arg2 the [LinuxTrayAction]'s code, [KEY_ARGUMENT]. */
    const val MSG_ACTION = 3

    /** From the service: [KEY_ITEMS], every item in the order they came. */
    const val MSG_ITEMS = 100

    const val KEY_ITEMS = "items"
    const val KEY_ID = "id"
    const val KEY_TITLE = "title"
    const val KEY_TOOLTIP = "tooltip"
    const val KEY_STATUS = "status"
    const val KEY_IS_MENU = "isMenu"
    const val KEY_ICON = "icon"
    const val KEY_MENU = "menu"
    const val KEY_LABEL = "label"
    const val KEY_FLAGS = "flags"
    const val KEY_CHILDREN = "children"
    const val KEY_ARGUMENT = "argument"

    const val STATUS_PASSIVE = 0
    const val STATUS_NEEDS_ATTENTION = 2

    const val FLAG_DISABLED = 1
    const val FLAG_SEPARATOR = 2
    const val FLAG_CHECKBOX = 4
    const val FLAG_RADIO = 8
    const val FLAG_CHECKED = 16
}

/** What the person did with a tray icon. */
enum class LinuxTrayAction(val code: Int) {
    Activate(0),
    SecondaryActivate(1),
    ContextMenu(2),
    ScrollVertical(3),
    ScrollHorizontal(4),
    MenuOpened(5),
    MenuClicked(6),
}
