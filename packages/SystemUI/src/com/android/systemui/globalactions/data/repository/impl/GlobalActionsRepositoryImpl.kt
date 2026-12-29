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

package com.android.systemui.globalactions.data.repository.impl

import android.content.Context
import android.util.Log
import com.android.internal.R
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.globalactions.data.repository.GlobalActionsRepository
import com.android.systemui.globalactions.shared.model.GlobalActionType
import com.android.systemui.globalactions.shared.model.RestartToWindows
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Encapsulates application state for global actions. */
@SysUISingleton
class GlobalActionsRepositoryImpl
@Inject
constructor(@param:Application private val context: Context) : GlobalActionsRepository {
    private val _isVisible: MutableStateFlow<Boolean> = MutableStateFlow(false)
    /** Is the global actions dialog visible. */
    override val isVisible = _isVisible.asStateFlow()

    /** Sets whether the global actions dialog is visible. */
    override fun setVisible(isVisible: Boolean) {
        _isVisible.value = isVisible
    }

    /** The list of available global actions. */
    override val possibleGlobalActions: List<GlobalActionType> =
        context.resources
            .getStringArray(R.array.config_globalActionsList)
            .mapNotNull { key ->
                val actionType = GlobalActionType.fromConfigKey(key)
                if (actionType == null) {
                    Log.e(TAG, "Invalid global action key in config_globalActionsList: $key")
                }
                actionType
            }
            .withRestartToWindows()

    /** "Restart to Windows" right after Restart, only where the startup menu can start Windows. */
    private fun List<GlobalActionType>.withRestartToWindows(): List<GlobalActionType> {
        val restartIndex = indexOf(GlobalActionType.RESTART)
        if (restartIndex < 0 || GlobalActionType.RESTART_WINDOWS in this) return this
        if (!RestartToWindows.isAvailable(context)) return this
        return toMutableList().apply { add(restartIndex + 1, GlobalActionType.RESTART_WINDOWS) }
    }

    /** Actions not available when device is unprovisioned */
    override val unprovisionedDeviceStateBlockList: List<GlobalActionType> =
        listOf(
            GlobalActionType.AIRPLANE,
            GlobalActionType.BUGREPORT,
            GlobalActionType.SILENT,
            GlobalActionType.USERS,
            GlobalActionType.LOCKDOWN,
            GlobalActionType.LOCK,
            GlobalActionType.SCREENSHOT,
            GlobalActionType.LOGOUT,
            GlobalActionType.SWITCH_USER,
            GlobalActionType.SYSTEM_UPDATE,
            GlobalActionType.RESTART_WINDOWS,
        )

    /**
     * Actions not available when device is locked. Restart to Windows opens a dialog in the
     * person's session, so it waits for the unlock.
     */
    override val lockedDeviceStateBlockList: List<GlobalActionType> =
        listOf(GlobalActionType.LOCK, GlobalActionType.RESTART_WINDOWS)

    companion object {
        private const val TAG = "GlobalActionsRepositoryImpl"
    }
}
