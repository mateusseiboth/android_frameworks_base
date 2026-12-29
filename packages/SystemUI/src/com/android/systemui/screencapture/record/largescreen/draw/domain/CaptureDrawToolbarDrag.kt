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

import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import kotlin.math.max
import kotlin.math.min

/** Where the toolbar sits with no offset, and its size, in window pixels. */
data class CaptureDrawToolbarHome(val x: Float, val y: Float, val width: Float, val height: Float)

private fun clamp(value: Float, low: Float, high: Float): Float {
    val clamped = max(low, min(value, high))
    return clamped.takeIf { it.isFinite() } ?: 0f
}

/** Keeps the whole toolbar inside a window of [boundsWidth] by [boundsHeight]. */
fun clampToolbarOffset(
    offset: CaptureDrawPoint,
    home: CaptureDrawToolbarHome,
    boundsWidth: Float,
    boundsHeight: Float,
): CaptureDrawPoint =
    CaptureDrawPoint(
        x = clamp(offset.x, -home.x, boundsWidth - home.x - home.width),
        y = clamp(offset.y, -home.y, boundsHeight - home.y - home.height),
    )
