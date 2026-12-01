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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.desktop.tray.LinuxTrayItem
import com.android.systemui.desktop.tray.LinuxTrayMenuEntry
import com.android.systemui.res.R

/**
 * The menu of a tray icon. A submenu takes the place of the menu it was opened from. Follows the
 * app's changes while it is open, and closes when the icon goes away.
 */
@Composable
fun LinuxTrayMenu(tray: LinuxTrayViewModel, itemId: Int, onDismiss: () -> Unit) {
    val items by tray.items.collectAsStateWithLifecycle()
    val item = items.firstOrNull { it.id == itemId }
    val isGone = item == null || item.menu.isEmpty()
    LaunchedEffect(isGone) { if (isGone) onDismiss() }
    if (item == null) return

    var path by remember { mutableStateOf(emptyList<Int>()) }
    val openEntries = remember(item, path) { findOpenEntries(item, path) }
    openEntries.lastOrNull()?.let { entry ->
        BackRow(entry.label, onClick = { path = path.dropLast(1) })
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
    val entries = openEntries.lastOrNull()?.children ?: item.menu
    val hasToggles = entries.any { it.isToggle }
    entries.forEach { entry ->
        key(entry.id) {
            MenuEntry(
                entry = entry,
                hasToggles = hasToggles,
                onClick = {
                    if (entry.children.isNotEmpty()) {
                        path = openEntries.map { it.id } + entry.id
                    } else {
                        tray.onMenuEntryClicked(item, entry)
                        onDismiss()
                    }
                },
            )
        }
    }
}

/** The submenus that are open, outermost first, as far as the menu still has them. */
private fun findOpenEntries(item: LinuxTrayItem, path: List<Int>): List<LinuxTrayMenuEntry> {
    val open = mutableListOf<LinuxTrayMenuEntry>()
    var level = item.menu
    for (id in path) {
        val entry = level.firstOrNull { it.id == id && it.children.isNotEmpty() } ?: break
        open += entry
        level = entry.children
    }
    return open
}

@Composable
private fun BackRow(label: String, onClick: () -> Unit) {
    PopupRow(onClick = onClick) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.accessibility_back),
            modifier = Modifier.size(PopupRowDimensions.IconSize),
        )
        PopupRowText(label)
    }
}

@Composable
private fun MenuEntry(entry: LinuxTrayMenuEntry, hasToggles: Boolean, onClick: () -> Unit) {
    if (entry.isSeparator) {
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        return
    }
    PopupRow(
        isEnabled = entry.isEnabled,
        onClick = onClick,
        modifier =
            if (entry.isToggle)
                Modifier.semantics { toggleableState = ToggleableState(entry.isChecked) }
            else Modifier,
    ) {
        if (hasToggles) ToggleMark(entry)
        PopupRowText(entry.label)
        if (entry.children.isNotEmpty()) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(PopupRowDimensions.IconSize),
            )
        }
    }
}

@Composable
private fun ToggleMark(entry: LinuxTrayMenuEntry) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(PopupRowDimensions.IconSize),
    ) {
        if (entry.isRadio) {
            RadioButton(selected = entry.isChecked, onClick = null)
        } else if (entry.isToggle && entry.isChecked) {
            Icon(imageVector = Icons.Default.Check, contentDescription = null)
        }
    }
}

/** A row of a popup of the tray, a menu entry or an icon of the overflow. */
@Composable
internal fun PopupRow(
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = isEnabled, role = Role.Button, onClick = onClick)
                .heightIn(min = 36.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .alpha(if (isEnabled) 1f else 0.38f),
        content = content,
    )
}

@Composable
internal fun RowScope.PopupRowText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
}

internal object PopupRowDimensions {
    val IconSize = 20.dp
}
