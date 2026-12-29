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

package com.android.wm.shell.desktopmode

import android.annotation.StringRes
import android.graphics.Rect
import com.android.wm.shell.R

/**
 * PC: the snap layouts of the layout menu (thirds, two thirds and quarters). Each one is a block
 * of cells of a grid of [COLUMNS] columns and [ROWS] rows laid over the display's stable bounds:
 * six columns hold both halves and thirds, two rows hold the quarters. The halves stay on the
 * menu's snap left and right buttons, which tile the window
 * ([DesktopTasksController.SnapPosition]).
 */
enum class SnapLayout(
    val columnStart: Int,
    val columnEnd: Int,
    val rowStart: Int,
    val rowEnd: Int,
    @StringRes val labelRes: Int,
) {
    LEFT_THIRD(0, 2, 0, 2, R.string.desktop_mode_snap_layout_left_third),
    CENTER_THIRD(2, 4, 0, 2, R.string.desktop_mode_snap_layout_center_third),
    RIGHT_THIRD(4, 6, 0, 2, R.string.desktop_mode_snap_layout_right_third),
    LEFT_TWO_THIRDS(0, 4, 0, 2, R.string.desktop_mode_snap_layout_left_two_thirds),
    RIGHT_TWO_THIRDS(2, 6, 0, 2, R.string.desktop_mode_snap_layout_right_two_thirds),
    TOP_LEFT_QUARTER(0, 3, 0, 1, R.string.desktop_mode_snap_layout_top_left_quarter),
    TOP_RIGHT_QUARTER(3, 6, 0, 1, R.string.desktop_mode_snap_layout_top_right_quarter),
    BOTTOM_LEFT_QUARTER(0, 3, 1, 2, R.string.desktop_mode_snap_layout_bottom_left_quarter),
    BOTTOM_RIGHT_QUARTER(3, 6, 1, 2, R.string.desktop_mode_snap_layout_bottom_right_quarter);

    /**
     * The region of this layout inside [area], the display's stable bounds. Neighbouring layouts
     * share their edges exactly, so two windows snapped side by side neither overlap nor leave a
     * gap.
     */
    fun getBoundsIn(area: Rect): Rect =
        Rect(
            area.left + area.width() * columnStart / COLUMNS,
            area.top + area.height() * rowStart / ROWS,
            area.left + area.width() * columnEnd / COLUMNS,
            area.top + area.height() * rowEnd / ROWS,
        )

    companion object {
        /** Columns of the grid: halves are three columns wide, thirds two. */
        const val COLUMNS = 6

        /** Rows of the grid: quarters are one row high. */
        const val ROWS = 2

        /**
         * The groups the layout menu shows, each drawn as a small screen split into its layouts:
         * three thirds, two thirds on the left, two thirds on the right, and four quarters.
         */
        @JvmField
        val MENU_GROUPS: List<List<SnapLayout>> =
            listOf(
                listOf(LEFT_THIRD, CENTER_THIRD, RIGHT_THIRD),
                listOf(LEFT_TWO_THIRDS, RIGHT_THIRD),
                listOf(LEFT_THIRD, RIGHT_TWO_THIRDS),
                listOf(
                    TOP_LEFT_QUARTER,
                    TOP_RIGHT_QUARTER,
                    BOTTOM_LEFT_QUARTER,
                    BOTTOM_RIGHT_QUARTER,
                ),
            )
    }
}
