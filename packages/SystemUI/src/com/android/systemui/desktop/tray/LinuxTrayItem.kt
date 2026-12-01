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

import android.graphics.Bitmap
import android.os.Bundle

/** The tray icon of a Linux app and its menu. */
data class LinuxTrayItem(
    val id: Int,
    val title: String,
    val tooltip: String,
    val isPassive: Boolean,
    val needsAttention: Boolean,
    val isMenu: Boolean,
    val icon: Bitmap?,
    val menu: List<LinuxTrayMenuEntry>,
) {
    val description: String
        get() = tooltip.ifEmpty { title }

    /** A click opens the menu instead of going to the app. */
    val opensMenu: Boolean
        get() = isMenu && menu.isNotEmpty()
}

data class LinuxTrayMenuEntry(
    val id: Int,
    val label: String,
    private val flags: Int,
    val children: List<LinuxTrayMenuEntry>,
) {
    val isEnabled
        get() = !has(LinuxTrayContract.FLAG_DISABLED)

    val isSeparator
        get() = has(LinuxTrayContract.FLAG_SEPARATOR)

    val isRadio
        get() = has(LinuxTrayContract.FLAG_RADIO)

    val isToggle
        get() = isRadio || has(LinuxTrayContract.FLAG_CHECKBOX)

    val isChecked
        get() = has(LinuxTrayContract.FLAG_CHECKED)

    private fun has(flag: Int) = flags and flag != 0
}

/**
 * Reads the items from PcWayland's message. Titles, icons and menus come from apps inside the
 * containers: everything is limited again here, and what does not fit is left out.
 */
internal object LinuxTrayParser {
    private const val MAX_ITEMS = 24
    private const val MAX_MENU_ENTRIES = 200
    private const val MAX_MENU_DEPTH = 4
    private const val MAX_TEXT = 256
    private const val MAX_ICON_PX = 128

    /** Throws a RuntimeException when the message is not what the contract says. */
    fun parse(data: Bundle): List<LinuxTrayItem> =
        data
            .bundles(LinuxTrayContract.KEY_ITEMS)
            .take(MAX_ITEMS)
            .map(::parseItem)
            .distinctBy(LinuxTrayItem::id)

    private fun parseItem(item: Bundle): LinuxTrayItem {
        val status = item.getInt(LinuxTrayContract.KEY_STATUS)
        return LinuxTrayItem(
            id = item.getInt(LinuxTrayContract.KEY_ID),
            title = item.text(LinuxTrayContract.KEY_TITLE),
            tooltip = item.text(LinuxTrayContract.KEY_TOOLTIP),
            isPassive = status == LinuxTrayContract.STATUS_PASSIVE,
            needsAttention = status == LinuxTrayContract.STATUS_NEEDS_ATTENTION,
            isMenu = item.getBoolean(LinuxTrayContract.KEY_IS_MENU),
            icon = parseIcon(item),
            menu = MenuReader().read(item.bundles(LinuxTrayContract.KEY_MENU), depth = 1),
        )
    }

    private fun parseIcon(item: Bundle): Bitmap? =
        item.getParcelable(LinuxTrayContract.KEY_ICON, Bitmap::class.java)?.takeIf {
            it.width in 1..MAX_ICON_PX && it.height in 1..MAX_ICON_PX
        }

    /** One menu: entries count against the same limit whatever their level, and ids do not repeat. */
    private class MenuReader {
        private val ids = HashSet<Int>()

        fun read(entries: List<Bundle>, depth: Int): List<LinuxTrayMenuEntry> {
            if (depth > MAX_MENU_DEPTH) return emptyList()
            return entries.mapNotNull { entry ->
                val id = entry.getInt(LinuxTrayContract.KEY_ID)
                if (ids.size >= MAX_MENU_ENTRIES || !ids.add(id)) return@mapNotNull null
                LinuxTrayMenuEntry(
                    id = id,
                    label = entry.text(LinuxTrayContract.KEY_LABEL),
                    flags = entry.getInt(LinuxTrayContract.KEY_FLAGS),
                    children = read(entry.bundles(LinuxTrayContract.KEY_CHILDREN), depth + 1),
                )
            }
        }
    }

    private fun Bundle.bundles(key: String): List<Bundle> =
        getParcelableArrayList(key, Bundle::class.java).orEmpty().filterNotNull()

    private fun Bundle.text(key: String): String =
        getString(key).orEmpty().take(MAX_TEXT).filterNot(Char::isISOControl).trim()
}
