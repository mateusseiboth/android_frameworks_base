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

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawStroke
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawSwatch
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawTool

/** A tool button: its name, icon and keyboard shortcut (the same keys as the GNOME extension). */
internal data class CaptureDrawToolEntry(
    val tool: CaptureDrawTool,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val key: Key,
    val keyLabel: String,
)

internal val TOOL_ENTRIES: List<CaptureDrawToolEntry> =
    listOf(
        CaptureDrawToolEntry(
            CaptureDrawTool.SELECT,
            R.string.capture_draw_tool_select,
            R.drawable.ic_capture_draw_select,
            Key.X,
            "X",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.PEN,
            R.string.capture_draw_tool_pen,
            R.drawable.ic_capture_draw_pen,
            Key.D,
            "D",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.HIGHLIGHTER,
            R.string.capture_draw_tool_highlighter,
            R.drawable.ic_screenshot_editor_highlighter,
            Key.H,
            "H",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.LINE,
            R.string.capture_draw_tool_line,
            R.drawable.ic_capture_draw_line,
            Key.L,
            "L",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.ARROW,
            R.string.capture_draw_tool_arrow,
            R.drawable.ic_capture_draw_arrow,
            Key.A,
            "A",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.RECTANGLE,
            R.string.capture_draw_tool_rectangle,
            R.drawable.ic_capture_draw_rectangle,
            Key.R,
            "R",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.ELLIPSE,
            R.string.capture_draw_tool_ellipse,
            R.drawable.ic_capture_draw_ellipse,
            Key.E,
            "E",
        ),
        CaptureDrawToolEntry(
            CaptureDrawTool.TRIANGLE,
            R.string.capture_draw_tool_triangle,
            R.drawable.ic_capture_draw_triangle,
            Key.T,
            "T",
        ),
    )

internal val SWATCH_LABELS: Map<CaptureDrawSwatch, Int> =
    mapOf(
        CaptureDrawSwatch.RED to R.string.capture_draw_color_red,
        CaptureDrawSwatch.ORANGE to R.string.capture_draw_color_orange,
        CaptureDrawSwatch.YELLOW to R.string.capture_draw_color_yellow,
        CaptureDrawSwatch.GREEN to R.string.capture_draw_color_green,
        CaptureDrawSwatch.BLUE to R.string.capture_draw_color_blue,
        CaptureDrawSwatch.PURPLE to R.string.capture_draw_color_purple,
        CaptureDrawSwatch.WHITE to R.string.capture_draw_color_white,
        CaptureDrawSwatch.BLACK to R.string.capture_draw_color_black,
    )

/** A thickness button: its name and the size of the dot that shows it. */
internal data class CaptureDrawStrokeEntry(@StringRes val label: Int, val dotSize: Dp)

internal val STROKE_ENTRIES: Map<CaptureDrawStroke, CaptureDrawStrokeEntry> =
    mapOf(
        CaptureDrawStroke.THIN to CaptureDrawStrokeEntry(R.string.capture_draw_thin, 4.dp),
        CaptureDrawStroke.MEDIUM to CaptureDrawStrokeEntry(R.string.capture_draw_medium, 8.dp),
        CaptureDrawStroke.THICK to CaptureDrawStrokeEntry(R.string.capture_draw_thick, 12.dp),
    )
