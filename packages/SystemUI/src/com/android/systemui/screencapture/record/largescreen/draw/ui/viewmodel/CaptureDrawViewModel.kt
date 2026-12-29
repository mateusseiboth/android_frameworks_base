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
import com.android.systemui.screencapture.record.largescreen.draw.data.repository.CaptureDrawToolbarPositionRepository
import com.android.systemui.screencapture.record.largescreen.draw.domain.CaptureDrawToolbarHome
import com.android.systemui.screencapture.record.largescreen.draw.domain.clampToolbarOffset
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawing

/**
 * Drawing on the large-screen capture screen before the shot, ported from the GNOME Screenshot
 * Draw extension. Lives as long as one opening of the capture screen: closing it discards the
 * drawing. Only the toolbar position outlives it, in [positionRepository].
 *
 * @param readDisplaysKey names the connected displays, so a display change sends the toolbar back
 *   to the top.
 */
class CaptureDrawViewModel(
    private val positionRepository: CaptureDrawToolbarPositionRepository,
    private val readDisplaysKey: () -> String,
) {
    val board = CaptureDrawBoard()
    val toolbox = CaptureDrawToolbox()

    private var canvasWidth = 0
    private var canvasHeight = 0
    private var layoutKey: String? = null

    /** Offset of the toolbar from its home at the top of the screen, in window pixels. */
    var toolbarOffset: CaptureDrawPoint by mutableStateOf(CaptureDrawPoint.ORIGIN)
        private set

    /** The capture window got its size: restore the toolbar position saved for this layout. */
    fun onCanvasSizeChanged(width: Int, height: Int) {
        canvasWidth = width
        canvasHeight = height
        val key = "${readDisplaysKey()}|${width}x$height"
        if (key == layoutKey) return

        layoutKey = key
        toolbarOffset = positionRepository.offsetFor(key)
    }

    fun dragToolbar(delta: CaptureDrawPoint, home: CaptureDrawToolbarHome) {
        val key = layoutKey ?: return
        val moved = CaptureDrawPoint(toolbarOffset.x + delta.x, toolbarOffset.y + delta.y)
        toolbarOffset =
            clampToolbarOffset(moved, home, canvasWidth.toFloat(), canvasHeight.toFloat())
        positionRepository.save(key, toolbarOffset)
    }

    /** Starts a shape with the chosen tool. [unitPx] is the display density. */
    fun beginStroke(point: CaptureDrawPoint, unitPx: Float) {
        val tool = toolbox.tool.takeIf { it.isDrawing } ?: return
        board.begin(tool, toolbox.brushFor(unitPx), point)
    }

    fun extendStroke(point: CaptureDrawPoint) = board.extend(point)

    fun finishStroke() = board.finish()

    /** What gets burned into the screenshot, in the pixels of the capture window. */
    fun snapshot(): CaptureDrawing =
        CaptureDrawing(
            shapes = board.visibleShapes,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
        )
}
