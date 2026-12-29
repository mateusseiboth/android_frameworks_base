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

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawBrush
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawShape
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawTool
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private typealias ShapeRenderer = (Canvas, CaptureDrawShape) -> Unit

private const val HIGHLIGHTER_ALPHA = 0.35f
private const val HIGHLIGHTER_WIDTH_FACTOR = 3f
private const val MIN_HEAD_LENGTH_DP = 14f
private const val HEAD_LENGTH_PER_WIDTH = 4f
private const val HEAD_HALF_WIDTH_RATIO = 0.6f
private const val MIN_RADIUS_PX = 0.5f
private const val OPAQUE = 255

/**
 * Paints the shapes. The capture screen and the saved image use this same code, so what the person
 * sees is what gets saved.
 */
object CaptureDrawRenderer {

    fun render(canvas: Canvas, shapes: List<CaptureDrawShape>) {
        shapes.forEach { shape -> RENDERERS[shape.tool]?.invoke(canvas, shape) }
    }
}

private fun renderPen(canvas: Canvas, shape: CaptureDrawShape) {
    canvas.drawPath(polylineOf(shape.points), strokePaint(shape.brush))
}

private fun renderHighlighter(canvas: Canvas, shape: CaptureDrawShape) {
    val paint =
        strokePaint(shape.brush, HIGHLIGHTER_WIDTH_FACTOR).apply {
            alpha = (HIGHLIGHTER_ALPHA * OPAQUE).roundToInt()
        }
    canvas.drawPath(polylineOf(shape.points), paint)
}

private fun renderLine(canvas: Canvas, shape: CaptureDrawShape) {
    val (start, end) = endpointsOf(shape)
    canvas.drawPath(polylineOf(listOf(start, end)), strokePaint(shape.brush))
}

private fun renderArrow(canvas: Canvas, shape: CaptureDrawShape) {
    val (start, end) = endpointsOf(shape)
    val length = max(distanceBetween(start, end), 1f)
    val unitX = (end.x - start.x) / length
    val unitY = (end.y - start.y) / length
    val minHead = MIN_HEAD_LENGTH_DP * shape.brush.unitPx
    val headLength = min(length, max(minHead, shape.brush.strokeWidthPx * HEAD_LENGTH_PER_WIDTH))
    val halfWidth = headLength * HEAD_HALF_WIDTH_RATIO
    val base = CaptureDrawPoint(end.x - unitX * headLength, end.y - unitY * headLength)
    val head =
        listOf(
            end,
            CaptureDrawPoint(base.x - unitY * halfWidth, base.y + unitX * halfWidth),
            CaptureDrawPoint(base.x + unitY * halfWidth, base.y - unitX * halfWidth),
        )

    canvas.drawPath(polylineOf(listOf(start, base)), strokePaint(shape.brush))
    canvas.drawPath(polygonOf(head), fillPaint(shape.brush))
}

private fun polygonRenderer(
    cornersOf: (CaptureDrawPoint, CaptureDrawPoint) -> List<CaptureDrawPoint>
): ShapeRenderer = { canvas, shape ->
    val (start, end) = endpointsOf(shape)
    canvas.drawPath(polygonOf(cornersOf(start, end)), areaPaint(shape.brush))
}

private fun renderEllipse(canvas: Canvas, shape: CaptureDrawShape) {
    val (start, end) = endpointsOf(shape)
    val centerX = (start.x + end.x) / 2
    val centerY = (start.y + end.y) / 2
    val radiusX = max(abs(end.x - start.x) / 2, MIN_RADIUS_PX)
    val radiusY = max(abs(end.y - start.y) / 2, MIN_RADIUS_PX)
    val bounds = RectF(centerX - radiusX, centerY - radiusY, centerX + radiusX, centerY + radiusY)
    canvas.drawOval(bounds, areaPaint(shape.brush))
}

private fun rectangleCorners(
    start: CaptureDrawPoint,
    end: CaptureDrawPoint,
): List<CaptureDrawPoint> =
    listOf(start, CaptureDrawPoint(end.x, start.y), end, CaptureDrawPoint(start.x, end.y))

private fun triangleCorners(
    start: CaptureDrawPoint,
    end: CaptureDrawPoint,
): List<CaptureDrawPoint> =
    listOf(
        CaptureDrawPoint((start.x + end.x) / 2, start.y),
        end,
        CaptureDrawPoint(start.x, end.y),
    )

private fun endpointsOf(shape: CaptureDrawShape): Pair<CaptureDrawPoint, CaptureDrawPoint> {
    val start = shape.points.firstOrNull() ?: CaptureDrawPoint.ORIGIN
    return start to (shape.points.lastOrNull() ?: start)
}

// A single point still gets a segment, so a click with the pen leaves a dot.
private fun polylineOf(points: List<CaptureDrawPoint>): Path {
    val path = Path()
    val first = points.firstOrNull() ?: return path
    path.moveTo(first.x, first.y)
    points.drop(1).ifEmpty { listOf(first) }.forEach { point -> path.lineTo(point.x, point.y) }
    return path
}

private fun polygonOf(points: List<CaptureDrawPoint>): Path = polylineOf(points).apply { close() }

private fun areaPaint(brush: CaptureDrawBrush): Paint =
    when (brush.isFilled) {
        true -> fillPaint(brush)
        false -> strokePaint(brush)
    }

private fun strokePaint(brush: CaptureDrawBrush, widthFactor: Float = 1f): Paint =
    basePaint(brush).apply {
        style = Paint.Style.STROKE
        strokeWidth = brush.strokeWidthPx * widthFactor
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

private fun fillPaint(brush: CaptureDrawBrush): Paint =
    basePaint(brush).apply { style = Paint.Style.FILL }

private fun basePaint(brush: CaptureDrawBrush): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = brush.color }

private val RENDERERS: Map<CaptureDrawTool, ShapeRenderer> =
    mapOf(
        CaptureDrawTool.PEN to ::renderPen,
        CaptureDrawTool.HIGHLIGHTER to ::renderHighlighter,
        CaptureDrawTool.LINE to ::renderLine,
        CaptureDrawTool.ARROW to ::renderArrow,
        CaptureDrawTool.RECTANGLE to polygonRenderer(::rectangleCorners),
        CaptureDrawTool.ELLIPSE to ::renderEllipse,
        CaptureDrawTool.TRIANGLE to polygonRenderer(::triangleCorners),
    )
