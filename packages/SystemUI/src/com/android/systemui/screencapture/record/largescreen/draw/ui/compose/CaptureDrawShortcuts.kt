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

package com.android.systemui.screencapture.record.largescreen.draw.ui.compose

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.android.systemui.screencapture.record.largescreen.draw.ui.viewmodel.CaptureDrawViewModel

private typealias ShortcutAction = (CaptureDrawViewModel) -> Unit

private val PLAIN_SHORTCUTS: Map<Key, ShortcutAction> =
    TOOL_ENTRIES.associate { entry ->
        entry.key to { viewModel: CaptureDrawViewModel -> viewModel.toolbox.selectTool(entry.tool) }
    } + (Key.F to { viewModel: CaptureDrawViewModel -> viewModel.toolbox.toggleFill() })

// Enter (or Ctrl+Enter) takes the shot while a drawing tool is chosen. With Select area the key
// goes on to the area selection, which captures on Enter by itself.
private val CAPTURE_KEYS: Set<Key> = setOf(Key.Enter, Key.NumPadEnter)

private val CONTROL_SHORTCUTS: Map<Key, ShortcutAction> =
    mapOf(Key.Z to { viewModel: CaptureDrawViewModel -> viewModel.board.undo() })

/**
 * Keyboard shortcuts of the drawing toolbar: X, D, H, L, A, R, E and T pick a tool, F toggles the
 * fill, Ctrl+Z undoes, and Enter or Ctrl+Enter call [onCapture] while a drawing tool is chosen.
 * Returns whether the key was used. The capture screen's own keys (Enter with Select area, Space,
 * arrows) keep working.
 */
fun CaptureDrawViewModel.onShortcut(event: KeyEvent, onCapture: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.isAltPressed || event.isMetaPressed) return false
    if (event.key in CAPTURE_KEYS && toolbox.tool.isDrawing) {
        onCapture()
        return true
    }

    val table = CONTROL_SHORTCUTS.takeIf { event.isCtrlPressed } ?: PLAIN_SHORTCUTS
    val action = table[event.key] ?: return false
    action(this)
    return true
}
