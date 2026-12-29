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

package com.android.systemui.screencapture.record.largescreen.draw.shared.model

import androidx.annotation.ColorInt

/**
 * Tools of the drawing toolbar on the capture screen. [SELECT] keeps the original area selection;
 * every other tool draws.
 */
enum class CaptureDrawTool(val isDrawing: Boolean) {
    SELECT(isDrawing = false),
    PEN(isDrawing = true),
    HIGHLIGHTER(isDrawing = true),
    LINE(isDrawing = true),
    ARROW(isDrawing = true),
    RECTANGLE(isDrawing = true),
    ELLIPSE(isDrawing = true),
    TRIANGLE(isDrawing = true),
}

/** The eight colors of the toolbar, the same as the GNOME Screenshot Draw extension. */
enum class CaptureDrawSwatch(@ColorInt val color: Int) {
    RED(0xFFE01B24.toInt()),
    ORANGE(0xFFFF7800.toInt()),
    YELLOW(0xFFF6D32D.toInt()),
    GREEN(0xFF33D17A.toInt()),
    BLUE(0xFF3584E4.toInt()),
    PURPLE(0xFF9141AC.toInt()),
    WHITE(0xFFFFFFFF.toInt()),
    BLACK(0xFF000000.toInt()),
}

/** Line thickness in dp. */
enum class CaptureDrawStroke(val widthDp: Float) {
    THIN(2f),
    MEDIUM(5f),
    THICK(10f),
}

/** A point in display pixels (the capture window covers the whole display). */
data class CaptureDrawPoint(val x: Float, val y: Float) {
    companion object {
        val ORIGIN = CaptureDrawPoint(0f, 0f)
    }
}

/**
 * Paint of one shape. [unitPx] is the display density when the shape was drawn, so a stroke keeps
 * its size in the saved image.
 */
data class CaptureDrawBrush(
    @ColorInt val color: Int,
    val stroke: CaptureDrawStroke,
    val isFilled: Boolean,
    val unitPx: Float,
) {
    val strokeWidthPx: Float
        get() = stroke.widthDp * unitPx
}

/** One drawn shape: a freehand trace, or a start and an end point for the anchored shapes. */
data class CaptureDrawShape(
    val tool: CaptureDrawTool,
    val brush: CaptureDrawBrush,
    val points: List<CaptureDrawPoint>,
)

/**
 * Everything drawn on the capture screen when the capture starts. [canvasWidth] and
 * [canvasHeight] are the size of the capture window, in the same pixels as the shapes.
 */
data class CaptureDrawing(
    val shapes: List<CaptureDrawShape>,
    val canvasWidth: Int,
    val canvasHeight: Int,
) {
    val isEmpty: Boolean
        get() = shapes.isEmpty()

    companion object {
        val EMPTY = CaptureDrawing(shapes = emptyList(), canvasWidth = 0, canvasHeight = 0)
    }
}
