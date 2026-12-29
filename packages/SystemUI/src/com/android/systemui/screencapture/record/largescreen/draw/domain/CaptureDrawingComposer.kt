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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawing

private const val TAG = "CaptureDrawingComposer"

/** Burns the drawing of the capture screen into the captured image. */
object CaptureDrawingComposer {

    /**
     * Returns [captured] with [drawing] painted on it. [region] is the part of the display that
     * [captured] shows, in the pixels of the drawing. Without a drawing, or if painting fails, the
     * original image comes back, so the screenshot is never lost.
     *
     * The result stays a hardware bitmap: ScreenshotRequest only carries hardware bitmaps.
     */
    fun burnInto(captured: Bitmap, drawing: CaptureDrawing, region: Rect): Bitmap {
        if (drawing.isEmpty || region.isEmpty) return captured

        return try {
            paint(captured, drawing, region) ?: captured
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not add the drawing to the screenshot; saving it without", e)
            captured
        }
    }

    private fun paint(captured: Bitmap, drawing: CaptureDrawing, region: Rect): Bitmap? {
        val software = captured.copy(Bitmap.Config.ARGB_8888, /* isMutable= */ true) ?: return null
        val canvas = Canvas(software)
        canvas.scale(
            software.width / region.width().toFloat(),
            software.height / region.height().toFloat(),
        )
        canvas.translate(-region.left.toFloat(), -region.top.toFloat())
        CaptureDrawRenderer.render(canvas, drawing.shapes)

        val hardware = software.copy(Bitmap.Config.HARDWARE, /* isMutable= */ false)
        software.recycle()
        return hardware
    }
}
