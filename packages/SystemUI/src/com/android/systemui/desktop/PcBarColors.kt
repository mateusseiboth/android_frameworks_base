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

package com.android.systemui.desktop

import androidx.compose.ui.graphics.Color

/**
 * Colors of a PC's bars, the same as the launcher's taskbar (Launcher3's pc_bar_colors.xml), so the
 * status contents sit on the bar without a seam. Solid surfaces: the bars are never translucent
 * nor blurred, which would cost a full screen pass per frame.
 */
data class PcBarColors(
    val surface: Color,
    val line: Color,
    val chip: Color,
    val chipHover: Color,
    val text: Color,
    val muted: Color,
    val badge: Color,
    val badgeText: Color,
) {
    companion object {
        private val Light =
            PcBarColors(
                surface = Color(0xFFFBFAFD),
                line = Color(0xFFE3E0EA),
                chip = Color(0xFFEEEBF4),
                chipHover = Color(0xFFE5E1EE),
                text = Color(0xFF1C1A22),
                muted = Color(0xFF625E6C),
                badge = Color(0xFFF59E42),
                badgeText = Color(0xFF1C1A22),
            )

        private val Dark =
            PcBarColors(
                surface = Color(0xFF1C1A23),
                line = Color(0xFF2D2A36),
                chip = Color(0xFF2A2733),
                chipHover = Color(0xFF34303F),
                text = Color(0xFFF2F0F7),
                muted = Color(0xFFAAA5B6),
                badge = Color(0xFFF59E42),
                badgeText = Color(0xFF1C1A22),
            )

        /** The colors of the system's theme. */
        fun of(isDarkTheme: Boolean): PcBarColors = if (isDarkTheme) Dark else Light
    }
}
