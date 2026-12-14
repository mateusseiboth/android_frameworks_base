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

package com.android.systemui.statusbar.quickactions.media.ui.viewmodel

import com.android.systemui.media.controls.ui.controller.MediaHierarchyManager
import com.android.systemui.media.controls.ui.view.MediaHost
import com.android.systemui.media.controls.ui.view.MediaHostState
import com.android.systemui.media.dagger.MediaModule
import com.android.systemui.media.pulse.ui.viewmodel.PulseViewModel
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import com.android.systemui.statusbar.quickactions.popups.ui.viewmodel.StatusBarPopupViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import javax.inject.Named

/**
 * The popup of the bar's media chip. With the media controls in Compose it shows the PC's media
 * player ([PulseViewModel]), every session that plays, with a media notification or not; else the
 * legacy carousel in [mediaHost].
 */
class MediaControlPopupViewModel
@AssistedInject
constructor(
    val pulseViewModelFactory: PulseViewModel.Factory,
    @param:Named(MediaModule.POPUP) val mediaHost: MediaHost,
    private val quickActionsInteractor: QuickActionsInteractor,
) : StatusBarPopupViewModel {

    init {
        with(mediaHost) {
            expansion = MediaHostState.EXPANDED
            expandedMatchesParentHeight = true
            showsOnlyActiveMedia = true
            falsingProtectionNeeded = false
            disableScrolling = true
            init(MediaHierarchyManager.LOCATION_STATUS_BAR_POPUP)
        }
    }

    /** Closes the popup: the player opened the app. */
    fun close() {
        quickActionsInteractor.close()
    }

    @AssistedFactory
    interface Factory : StatusBarPopupViewModel.Factory.MediaControl {
        override fun create(): MediaControlPopupViewModel
    }
}
