/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.statusbar.quickactions.ui.compose.QuickActions
import kotlin.time.Duration.Companion.milliseconds

/**
 * The popups of the bar's chips (calendar, media, screen recording...) move out of the bar they
 * open from while they fade in: down from the top bar, up from the single bar at the bottom. They
 * go back into it as they close.
 */
fun TransitionBuilder.toQuickActionsTransition(
    durationScale: Double = 1.0,
    isSingleBar: Boolean = PcSingleBar.isEnabledInProcess(),
) {
    spec =
        tween(
            durationMillis = (PcPanelMotion.Duration * durationScale).inWholeMilliseconds.toInt(),
            easing = PcPanelMotion.Easing,
        )

    fade(QuickActions.Elements.Panel)
    translate(
        QuickActions.Elements.Panel,
        y = if (isSingleBar) PcPanelMotion.Distance else -PcPanelMotion.Distance,
    )
}

/**
 * How a PC's panels open from a bar and close back into it, so they all move alike: the notification
 * and quick settings panels' duration and curve (their 300 ms tween, [toNotificationsShadeTransition]),
 * [Distance] away from the bar and see through at first. PcClipboard's panel (ui/PanelScreen.kt,
 * PanelMotion) and Launcher3's Start menu on the desktop (TaskbarAllAppsSlideInView) use the same
 * values: change them together.
 */
object PcPanelMotion {
    val Duration = 300.milliseconds
    val Easing = FastOutSlowInEasing
    val Distance = 48.dp
}
