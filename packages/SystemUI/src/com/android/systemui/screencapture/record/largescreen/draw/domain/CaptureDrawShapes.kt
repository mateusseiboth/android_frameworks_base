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

package com.android.systemui.screencapture.record.largescreen.draw.domain

import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawBrush
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawShape
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawTool
import kotlin.math.hypot

/** How a shape grows while the pointer moves, and when it is big enough to keep. */
private interface ShapeKind {
    fun grow(shape: CaptureDrawShape, point: CaptureDrawPoint): CaptureDrawShape

    fun isVisible(shape: CaptureDrawShape): Boolean
}

// Shorter drags than this are clicks, not shapes.
private const val MIN_DRAG_PX = 3f

/** Pen and highlighter: every pointer position joins the trace. */
private object Freehand : ShapeKind {
    override fun grow(shape: CaptureDrawShape, point: CaptureDrawPoint): CaptureDrawShape {
        if (shape.points.lastOrNull() == point) return shape
        return shape.copy(points = shape.points + point)
    }

    override fun isVisible(shape: CaptureDrawShape): Boolean = shape.points.isNotEmpty()
}

/** Line, arrow and the closed shapes: the first point stays, the second follows the pointer. */
private object Anchored : ShapeKind {
    override fun grow(shape: CaptureDrawShape, point: CaptureDrawPoint): CaptureDrawShape =
        shape.copy(points = shape.points.take(1) + point)

    override fun isVisible(shape: CaptureDrawShape): Boolean {
        val start = shape.points.firstOrNull() ?: return false
        val end = shape.points.getOrNull(1) ?: return false
        return distanceBetween(start, end) >= MIN_DRAG_PX
    }
}

private val SHAPE_KINDS: Map<CaptureDrawTool, ShapeKind> =
    mapOf(
        CaptureDrawTool.PEN to Freehand,
        CaptureDrawTool.HIGHLIGHTER to Freehand,
        CaptureDrawTool.LINE to Anchored,
        CaptureDrawTool.ARROW to Anchored,
        CaptureDrawTool.RECTANGLE to Anchored,
        CaptureDrawTool.ELLIPSE to Anchored,
        CaptureDrawTool.TRIANGLE to Anchored,
    )

fun distanceBetween(a: CaptureDrawPoint, b: CaptureDrawPoint): Float = hypot(b.x - a.x, b.y - a.y)

fun startShape(
    tool: CaptureDrawTool,
    brush: CaptureDrawBrush,
    point: CaptureDrawPoint,
): CaptureDrawShape = CaptureDrawShape(tool = tool, brush = brush, points = listOf(point))

fun growShape(shape: CaptureDrawShape, point: CaptureDrawPoint): CaptureDrawShape =
    SHAPE_KINDS[shape.tool]?.grow(shape, point) ?: shape

fun isVisibleShape(shape: CaptureDrawShape): Boolean =
    SHAPE_KINDS[shape.tool]?.isVisible(shape) ?: false
