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
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawBrush
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawStroke
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawSwatch
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawTool

/** The chosen tool, color, thickness and fill of the drawing toolbar. */
class CaptureDrawToolbox {
    var tool: CaptureDrawTool by mutableStateOf(CaptureDrawTool.SELECT)
        private set

    var swatch: CaptureDrawSwatch by mutableStateOf(CaptureDrawSwatch.RED)
        private set

    var stroke: CaptureDrawStroke by mutableStateOf(CaptureDrawStroke.MEDIUM)
        private set

    var isFilled: Boolean by mutableStateOf(false)
        private set

    fun selectTool(newTool: CaptureDrawTool) {
        tool = newTool
    }

    fun resetTool() {
        tool = CaptureDrawTool.SELECT
    }

    fun pickSwatch(newSwatch: CaptureDrawSwatch) {
        swatch = newSwatch
    }

    fun pickStroke(newStroke: CaptureDrawStroke) {
        stroke = newStroke
    }

    fun toggleFill() {
        isFilled = !isFilled
    }

    fun brushFor(unitPx: Float): CaptureDrawBrush =
        CaptureDrawBrush(
            color = swatch.color,
            stroke = stroke,
            isFilled = isFilled,
            unitPx = unitPx,
        )
}
