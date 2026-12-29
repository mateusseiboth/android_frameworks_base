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

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface

/** The tools of the screenshot editor's toolbar. */
enum class MarkupTool {
    PEN,
    HIGHLIGHTER,
    TEXT,
    CROP,
}

/** Something drawn over the screenshot. Coordinates are in the screenshot's own pixels. */
sealed interface Mark {
    fun draw(canvas: Canvas)
}

/** A freehand line of the pen or the highlighter. */
class StrokeMark(private val path: Path, private val paint: Paint) : Mark {
    override fun draw(canvas: Canvas) {
        canvas.drawPath(path, paint)
    }
}

/** A text box: [x] is its left edge and [y] the baseline of its first line. */
class TextMark(var text: String, var x: Float, var y: Float, private val paint: Paint) : Mark {
    private val lines: List<String>
        get() = text.split('\n')

    override fun draw(canvas: Canvas) {
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, x, y + index * paint.fontSpacing, paint)
        }
    }

    /** Whether the point falls on the text, with [margin] around it to make it easy to pick. */
    fun contains(px: Float, py: Float, margin: Float): Boolean {
        val all = lines
        val right = x + all.maxOf { paint.measureText(it) }
        val top = y + paint.ascent()
        val bottom = y + (all.size - 1) * paint.fontSpacing + paint.descent()
        return px >= x - margin && px <= right + margin && py >= top - margin &&
            py <= bottom + margin
    }
}

/** The paints of each tool. Sizes are already in screenshot pixels. */
object MarkPaints {
    /** The highlighter lets the screenshot show through. */
    private const val HIGHLIGHTER_ALPHA = 0x66

    fun pen(color: Int, width: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }

    fun highlighter(color: Int, width: Float): Paint =
        pen(withAlpha(color, HIGHLIGHTER_ALPHA), width).apply { strokeCap = Paint.Cap.SQUARE }

    /** Text gets a soft outline of the opposite brightness so it reads on any background. */
    fun text(color: Int, size: Float, outline: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setShadowLayer(outline, 0f, 0f, contrastOf(color))
        }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun contrastOf(color: Int): Int =
        if (Color.luminance(color) > 0.5f) Color.BLACK else Color.WHITE
}
