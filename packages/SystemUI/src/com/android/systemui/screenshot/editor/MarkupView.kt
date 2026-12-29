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

package com.android.systemui.screenshot.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.android.internal.R as InternalR
import kotlin.math.hypot
import kotlin.math.min

/**
 * Shows the screenshot fitted in the view and keeps what is drawn over it. Marks are kept in the
 * screenshot's own pixels, so resizing the window does not move them and [render] draws them at
 * full size.
 */
class MarkupView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    interface Listener {
        /** Where the screenshot is drawn inside this view changed. */
        fun onImageBoundsChanged(bounds: RectF)

        fun onHistoryChanged(canUndo: Boolean, canRedo: Boolean)

        /** A tap with the text tool on an empty spot, in screenshot pixels. */
        fun onTextRequested(x: Float, y: Float)

        /** A tap with the text tool on a text box. */
        fun onTextEditRequested(mark: TextMark)
    }

    var listener: Listener? = null
    var tool: MarkupTool = MarkupTool.PEN
    var markColor: Int = DEFAULT_COLOR
    var thick: Boolean = false

    /** The part kept by the crop, in screenshot pixels; outside it is dimmed. Null shows all. */
    var crop: Rect? = null
        set(value) {
            field = value
            invalidate()
        }

    private var bitmap: Bitmap? = null
    private val marks: MutableList<Mark> = ArrayList()
    private val undone: MutableList<Mark> = ArrayList()
    private val imageRect = RectF()
    private var scale = 1f

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shadePaint =
        Paint().apply {
            color =
                (context.getColor(InternalR.color.materialColorSurfaceContainer) and 0x00FFFFFF) or
                    (SHADE_ALPHA shl 24)
        }

    private var activePath: Path? = null
    private var lastX = 0f
    private var lastY = 0f

    private var picked: TextMark? = null
    private var downX = 0f
    private var downY = 0f
    private var pickedStartX = 0f
    private var pickedStartY = 0f
    private var movedPastSlop = false

    private val gestures: Map<MarkupTool, (MotionEvent) -> Boolean> =
        mapOf(
            MarkupTool.PEN to ::onStrokeTouch,
            MarkupTool.HIGHLIGHTER to ::onStrokeTouch,
            MarkupTool.TEXT to ::onTextTouch,
        )

    private val strokePaints: Map<MarkupTool, () -> Paint> =
        mapOf(
            MarkupTool.PEN to { MarkPaints.pen(markColor, toImagePx(sizeDp(PEN_WIDTHS_DP))) },
            MarkupTool.HIGHLIGHTER to {
                MarkPaints.highlighter(markColor, toImagePx(sizeDp(HIGHLIGHTER_WIDTHS_DP)))
            },
        )

    /** The screenshot's size in its own pixels, or null until it is loaded. */
    fun imageSize(): Rect? = bitmap?.let { Rect(0, 0, it.width, it.height) }

    fun showScreenshot(value: Bitmap) {
        bitmap = value
        updateImageRect()
        invalidate()
    }

    fun undo() {
        val mark = marks.removeLastOrNull() ?: return
        undone.add(mark)
        onHistoryChanged()
    }

    fun redo() {
        val mark = undone.removeLastOrNull() ?: return
        marks.add(mark)
        onHistoryChanged()
    }

    /** Adds a text box centred vertically on the tapped point, in screenshot pixels. */
    fun addText(x: Float, y: Float, text: String) {
        if (text.isEmpty()) return
        val paint =
            MarkPaints.text(markColor, toImagePx(sizeDp(TEXT_SIZES_DP)), toImagePx(TEXT_OUTLINE_DP))
        val baseline = y - (paint.ascent() + paint.descent()) / 2
        add(TextMark(text, x, baseline, paint))
    }

    /** Changes a text box; an empty text removes it. */
    fun updateText(mark: TextMark, text: String) {
        if (text.isEmpty()) {
            marks.remove(mark)
            onHistoryChanged()
            return
        }
        mark.text = text
        invalidate()
    }

    /** The screenshot with the marks, cut to [area] (screenshot pixels). */
    fun render(area: Rect): Bitmap? {
        val source = bitmap ?: return null
        val kept =
            Rect(area).takeIf { it.intersect(0, 0, source.width, source.height) }
                ?: Rect(0, 0, source.width, source.height)
        val output = Bitmap.createBitmap(kept.width(), kept.height(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.translate(-kept.left.toFloat(), -kept.top.toFloat())
        canvas.drawBitmap(source, 0f, 0f, null)
        marks.forEach { it.draw(canvas) }
        return output
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateImageRect()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val source = bitmap ?: return
        canvas.save()
        canvas.translate(imageRect.left, imageRect.top)
        canvas.scale(scale, scale)
        canvas.clipRect(0, 0, source.width, source.height)
        canvas.drawBitmap(source, 0f, 0f, bitmapPaint)
        marks.forEach { it.draw(canvas) }
        crop?.let { drawShade(canvas, source, it) }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || bitmap == null) return false
        return gestures[tool]?.invoke(event) ?: false
    }

    private fun onStrokeTouch(event: MotionEvent): Boolean {
        val x = toImageX(event.x)
        val y = toImageY(event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> startStroke(x, y)
            MotionEvent.ACTION_MOVE -> extendStroke(event)
            MotionEvent.ACTION_UP -> finishStroke(x, y)
            MotionEvent.ACTION_CANCEL -> {
                activePath = null
            }
        }
        invalidate()
        return true
    }

    private fun startStroke(x: Float, y: Float) {
        val paint = strokePaints[tool]?.invoke() ?: return
        val path = Path()
        path.moveTo(x, y)
        activePath = path
        lastX = x
        lastY = y
        add(StrokeMark(path, paint))
    }

    private fun extendStroke(event: MotionEvent) {
        val path = activePath ?: return
        for (i in 0 until event.historySize) {
            smoothLineTo(path, toImageX(event.getHistoricalX(i)), toImageY(event.getHistoricalY(i)))
        }
        smoothLineTo(path, toImageX(event.x), toImageY(event.y))
    }

    private fun smoothLineTo(path: Path, x: Float, y: Float) {
        path.quadTo(lastX, lastY, (x + lastX) / 2, (y + lastY) / 2)
        lastX = x
        lastY = y
    }

    private fun finishStroke(x: Float, y: Float) {
        activePath?.lineTo(x, y)
        activePath = null
    }

    private fun onTextTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> pickText(event)
            MotionEvent.ACTION_MOVE -> dragText(event)
            MotionEvent.ACTION_UP -> finishTextTouch(event)
            MotionEvent.ACTION_CANCEL -> {
                picked = null
            }
        }
        return true
    }

    private fun pickText(event: MotionEvent) {
        downX = event.x
        downY = event.y
        movedPastSlop = false
        val x = toImageX(event.x)
        val y = toImageY(event.y)
        val margin = toImagePx(TEXT_PICK_MARGIN_DP)
        val mark = marks.filterIsInstance<TextMark>().lastOrNull { it.contains(x, y, margin) }
        picked = mark
        pickedStartX = mark?.x ?: 0f
        pickedStartY = mark?.y ?: 0f
    }

    private fun dragText(event: MotionEvent) {
        val dx = event.x - downX
        val dy = event.y - downY
        movedPastSlop = movedPastSlop || hypot(dx, dy) > touchSlop
        val mark = picked ?: return
        if (!movedPastSlop) return
        mark.x = pickedStartX + dx / scale
        mark.y = pickedStartY + dy / scale
        invalidate()
    }

    private fun finishTextTouch(event: MotionEvent) {
        val mark = picked
        picked = null
        if (movedPastSlop) return
        if (mark != null) {
            listener?.onTextEditRequested(mark)
            return
        }
        val x = toImageX(event.x)
        val y = toImageY(event.y)
        if (!isInsideImage(x, y)) return
        listener?.onTextRequested(x, y)
    }

    private fun add(mark: Mark) {
        marks.add(mark)
        undone.clear()
        onHistoryChanged()
    }

    private fun onHistoryChanged() {
        invalidate()
        listener?.onHistoryChanged(marks.isNotEmpty(), undone.isNotEmpty())
    }

    private fun updateImageRect() {
        val source = bitmap ?: return
        val margin = IMAGE_MARGIN_DP * density
        val availableWidth = width - 2 * margin
        val availableHeight = height - 2 * margin
        if (availableWidth <= 0f || availableHeight <= 0f) return
        scale = min(availableWidth / source.width, availableHeight / source.height)
        val shownWidth = source.width * scale
        val shownHeight = source.height * scale
        val left = (width - shownWidth) / 2
        val top = (height - shownHeight) / 2
        imageRect.set(left, top, left + shownWidth, top + shownHeight)
        listener?.onImageBoundsChanged(imageRect)
    }

    private fun drawShade(canvas: Canvas, source: Bitmap, kept: Rect) {
        val w = source.width.toFloat()
        val h = source.height.toFloat()
        val top = kept.top.toFloat()
        val bottom = kept.bottom.toFloat()
        canvas.drawRect(0f, 0f, w, top, shadePaint)
        canvas.drawRect(0f, bottom, w, h, shadePaint)
        canvas.drawRect(0f, top, kept.left.toFloat(), bottom, shadePaint)
        canvas.drawRect(kept.right.toFloat(), top, w, bottom, shadePaint)
    }

    private fun isInsideImage(x: Float, y: Float): Boolean {
        val source = bitmap ?: return false
        return x >= 0f && y >= 0f && x <= source.width && y <= source.height
    }

    private fun sizeDp(sizes: Pair<Float, Float>): Float = if (thick) sizes.second else sizes.first

    private fun toImagePx(dp: Float): Float = dp * density / scale

    private fun toImageX(viewX: Float): Float = (viewX - imageRect.left) / scale

    private fun toImageY(viewY: Float): Float = (viewY - imageRect.top) / scale

    companion object {
        const val DEFAULT_COLOR = 0xFFE53935.toInt()

        /** Thin and thick, in dp of the screen at the zoom the mark is drawn. */
        private val PEN_WIDTHS_DP = 3f to 8f
        private val HIGHLIGHTER_WIDTHS_DP = 16f to 28f
        private val TEXT_SIZES_DP = 18f to 28f

        private const val TEXT_OUTLINE_DP = 3f
        private const val TEXT_PICK_MARGIN_DP = 12f
        private const val IMAGE_MARGIN_DP = 16f
        /** What the crop leaves out stays faintly visible. */
        private const val SHADE_ALPHA = 0xCC
    }
}
