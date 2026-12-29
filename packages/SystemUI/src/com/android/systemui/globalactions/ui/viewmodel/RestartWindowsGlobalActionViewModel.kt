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

package com.android.systemui.globalactions.ui.viewmodel

import com.android.systemui.common.shared.model.Icon
import com.android.systemui.globalactions.shared.model.GlobalActionType
import com.android.systemui.globalactions.shared.model.RestartToWindows
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * ViewModel for "Restart to Windows" in the QS power menu. The repository lists it only where the
 * startup menu can start Windows once ([RestartToWindows.isAvailable]); PcInstaller's dialog asks
 * and restarts.
 */
class RestartWindowsGlobalActionViewModel
@AssistedInject
constructor(private val activityStarter: ActivityStarter) : GlobalActionViewModel() {

    override val key = GlobalActionType.RESTART_WINDOWS

    override val state =
        GlobalActionUiState.Visible(
            key = key,
            icon =
                Icon.Resource(
                    resId = R.drawable.ic_global_actions_restart,
                    contentDescription = null,
                ),
            textResId = R.string.global_action_restart_windows,
            onClick = {
                activityStarter.postStartActivityDismissingKeyguard(
                    RestartToWindows.buildIntent(),
                    /* delay= */ 0,
                )
            },
        )

    @AssistedFactory
    interface Factory {
        fun create(): RestartWindowsGlobalActionViewModel
    }
}
