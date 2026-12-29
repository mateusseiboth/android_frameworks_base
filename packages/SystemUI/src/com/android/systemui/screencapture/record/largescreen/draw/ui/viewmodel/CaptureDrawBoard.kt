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

package com.android.systemui.screencapture.record.largescreen.draw.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.screencapture.record.largescreen.draw.domain.growShape
import com.android.systemui.screencapture.record.largescreen.draw.domain.isVisibleShape
import com.android.systemui.screencapture.record.largescreen.draw.domain.startShape
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawBrush
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawShape
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawTool

/**
 * The shapes drawn on the capture screen, with undo. Clearing is a step like any other, so it can
 * be undone too.
 */
class CaptureDrawBoard {
    private var shapes: List<CaptureDrawShape> by mutableStateOf(emptyList())
    private var history: List<List<CaptureDrawShape>> by mutableStateOf(emptyList())
    private var draft: CaptureDrawShape? by mutableStateOf(null)

    val isEmpty: Boolean
        get() = shapes.isEmpty()

    val canUndo: Boolean
        get() = history.isNotEmpty()

    /** The finished shapes plus the one being drawn. */
    val visibleShapes: List<CaptureDrawShape>
        get() = draft?.let { current -> shapes + current } ?: shapes

    fun begin(tool: CaptureDrawTool, brush: CaptureDrawBrush, point: CaptureDrawPoint) {
        draft = startShape(tool, brush, point)
    }

    fun extend(point: CaptureDrawPoint) {
        val current = draft ?: return
        draft = growShape(current, point)
    }

    fun finish() {
        val current = draft ?: return
        draft = null
        if (!isVisibleShape(current)) return
        commit(shapes + current)
    }

    fun undo() {
        val previous = history.lastOrNull() ?: return
        history = history.dropLast(1)
        shapes = previous
    }

    fun clear() {
        if (isEmpty) return
        commit(emptyList())
    }

    private fun commit(next: List<CaptureDrawShape>) {
        history = history + listOf(shapes)
        shapes = next
    }
}
