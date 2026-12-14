/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.battery.shared.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addSvg
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Instead of reading from xml, we can define the battery here with a single Path.
 *
 * PC icons (Slate): a 24 x 13.71 body with 2.74 corners, and a 2.4 x 5.49 cap one unit away. This is
 * the 17.5 x 10 dp battery of the 24 dp icon grid, scaled so the body stays 24 units wide.
 */
object BatteryFrame {
    val pathSpec =
        PathSpec(
            path =
                Path().apply {
                    addSvg(
                        "M2.743,0 L21.257,0 C22.772,0 24,1.228 24,2.743 L24,10.971 C24,12.486 22.772,13.714 21.257,13.714 L2.743,13.714 C1.228,13.714 0,12.486 0,10.971 L0,2.743 C0,1.228 1.228,0 2.743,0 Z M26.097,4.114 L26.303,4.114 C26.909,4.114 27.4,4.605 27.4,5.211 L27.4,8.503 C27.4,9.109 26.909,9.6 26.303,9.6 L26.097,9.6 C25.491,9.6 25,9.109 25,8.503 L25,5.211 C25,4.605 25.491,4.114 26.097,4.114 Z"
                    )
                },
            viewportHeight = 13.71.dp,
            viewportWidth = 27.4.dp,
        )

    val bodyPathSpec: PathSpec =
        PathSpec(
            path =
                Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(0f, 0f, 24f, 13.71f),
                            topLeft = CornerRadius(2.74f),
                            topRight = CornerRadius(2.74f),
                            bottomRight = CornerRadius(2.74f),
                            bottomLeft = CornerRadius(2.74f),
                        )
                    )
                },
            viewportWidth = 24.dp,
            viewportHeight = 13.71.dp,
        )

    val capPathSpec: PathSpec =
        PathSpec(
            path =
                Path().apply {
                    addSvg(
                        "M1.097,0 L1.303,0 C1.909,0 2.4,0.491 2.4,1.097 L2.4,4.389 C2.4,4.995 1.909,5.486 1.303,5.486 L1.097,5.486 C0.491,5.486 0,4.995 0,4.389 L0,1.097 C0,0.491 0.491,0 1.097,0 Z"
                    )
                },
            viewportWidth = 2.4.dp,
            viewportHeight = 5.49.dp,
        )

    /** The width of the drawable that is usable for inside elements */
    const val innerWidth = 24f

    /** The height of the drawable that is usable for inside elements */
    const val innerHeight = 13.71f

    /** Corner radius for the battery body */
    const val cornerRadius = 2.74f
}

/**
 * Encapsulates both the [Path] and the drawn dimensions of the internal SVG path. Use [scaleTo] to
 * determine the appropriate scale factor (x and y) to fit the frame into its container
 */
data class PathSpec(val path: Path, val viewportWidth: Dp, val viewportHeight: Dp) {
    /** Return the appropriate scale to achieve FIT_CENTER-type scaling */
    fun scaleTo(w: Float, h: Float): Float {
        // FIT_CENTER for the path, this determines how much we need to scale up to fit the bounds
        // without skewing
        val xScale = w / viewportWidth.value
        val yScale = h / viewportHeight.value

        return min(xScale, yScale)
    }

    fun scaledSize(scale: Float): Size =
        Size(width = viewportWidth.value * scale, height = viewportHeight.value * scale)
}
