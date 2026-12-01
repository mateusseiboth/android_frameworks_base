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
import com.android.systemui.LauncherProxyService
import com.android.systemui.LauncherProxyService.LauncherProxyListener
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import javax.inject.Inject

/**
 * Passes the taskbar's stash state, as Launcher3 reports it, to the status bar window of the single
 * bar ([PcSingleBar.reportTaskbarStashed]), so the two halves of the bar hide and show together.
 * Without a launcher the taskbar is not stashed.
 */
@SysUISingleton
class PcSingleBarTaskbarStartable
@Inject
constructor(
    @Application private val context: Context,
    private val launcherProxyService: LauncherProxyService,
) : CoreStartable {

    private val listener =
        object : LauncherProxyListener {
            override fun onConnectionChanged(isConnected: Boolean) {
                if (!isConnected) PcSingleBar.reportTaskbarStashed(false)
            }

            override fun onTaskbarStatusUpdated(visible: Boolean, stashed: Boolean) {
                PcSingleBar.reportTaskbarStashed(stashed)
            }
        }

    override fun start() {
        if (!PcSingleBar.isEnabled(context)) return
        launcherProxyService.addCallback(listener)
    }
}
