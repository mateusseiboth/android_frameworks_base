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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

/**
 * The gesture a desktop bar item keeps to itself (the sound icon): its down claims it, by the
 * MotionEvent's down time, and the bar's own drag handlers (the top bar's drag to the shade, the
 * single bar's swipe up to the panels) leave that gesture alone. The bar's handlers see the down
 * before or after the item, never between two gestures, so one claim at a time is enough. Main
 * thread only.
 */
object StatusBarGestureClaim {
    private var claimedDownTime: Long? = null

    fun claim(downTime: Long?) {
        claimedDownTime = downTime
    }

    /** Whether the gesture that went down at [downTime] was claimed. */
    fun isClaimed(downTime: Long?): Boolean = downTime != null && downTime == claimedDownTime
}
