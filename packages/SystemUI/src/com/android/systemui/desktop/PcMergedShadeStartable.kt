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

import android.content.Context
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The single bar opens the quick settings and the notifications together, from one button. They are
 * two overlays, and the scrim, the Back key and a swipe close one at a time: when one of the pair
 * closes, this closes the other, so a click outside or on the button leaves nothing behind. With
 * the separate panels ([PcBarSettings.SEPARATE_SHADE]) there is no pair.
 */
@SysUISingleton
class PcMergedShadeStartable
@Inject
constructor(
    @Application private val context: Context,
    @Application private val scope: CoroutineScope,
    private val sceneInteractor: SceneInteractor,
) : CoreStartable {

    override fun start() {
        if (!PcSingleBar.isEnabled(context) || PcBarSettings.isSeparateShade(context)) return
        scope.launch {
            var hadBoth = false
            sceneInteractor.currentOverlays.collect { overlays ->
                val hasNotifications = Overlays.NotificationsShade in overlays
                val hasQuickSettings = Overlays.QuickSettingsShade in overlays
                if (hadBoth && hasNotifications != hasQuickSettings) {
                    sceneInteractor.hideOverlay(
                        overlay =
                            if (hasNotifications) Overlays.NotificationsShade
                            else Overlays.QuickSettingsShade,
                        loggingReason = "PcMergedShadeStartable: the other half of the pair closed",
                    )
                }
                hadBoth = hasNotifications && hasQuickSettings
            }
        }
    }
}
