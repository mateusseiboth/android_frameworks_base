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

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.desktop.tray.LinuxTrayItem

/** The tray icons shown in the bar and the ones behind the arrow. */
internal class LinuxTrayLayout(val shown: List<LinuxTrayItem>, val overflow: List<LinuxTrayItem>) {
    companion object {
        private const val MAX_SHOWN = 5

        /** Passive icons have nothing to tell; of the others, those asking for attention first. */
        fun of(items: List<LinuxTrayItem>): LinuxTrayLayout {
            val shownIds =
                items
                    .filterNot { it.isPassive }
                    .sortedByDescending { it.needsAttention }
                    .take(MAX_SHOWN)
                    .map { it.id }
            val (shown, overflow) = items.partition { it.id in shownIds }
            return LinuxTrayLayout(shown, overflow)
        }
    }
}

/** The icons behind the arrow, with their names. Their menus open where this popup was. */
@Composable
fun LinuxTrayOverflow(tray: LinuxTrayViewModel, anchor: LinuxTrayAnchor, onDismiss: () -> Unit) {
    val items by tray.items.collectAsStateWithLifecycle()
    val overflow = remember(items) { LinuxTrayLayout.of(items).overflow }
    LaunchedEffect(overflow.isEmpty()) { if (overflow.isEmpty()) onDismiss() }
    overflow.forEach { item ->
        key(item.id) {
            PopupRow(
                onClick = {
                    onDismiss()
                    tray.onClicked(item, anchor)
                },
                modifier =
                    Modifier.linuxTrayPointer(
                        onSecondaryClick = {
                            onDismiss()
                            tray.onSecondaryClicked(item, anchor)
                        },
                        onMiddleClick = { tray.onMiddleClicked(item) },
                        onScroll = { x, y -> tray.onScrolled(item, x, y) },
                    ),
            ) {
                LinuxTrayIcon(
                    item = item,
                    tint = LocalContentColor.current,
                    size = PopupRowDimensions.IconSize,
                )
                PopupRowText(item.title.ifEmpty { item.tooltip })
            }
        }
    }
}
