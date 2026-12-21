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

import android.app.StatusBarManager
import android.content.Context
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.statusbar.CommandQueue
import com.android.systemui.statusbar.policy.KeyguardStateController
import javax.inject.Inject

/**
 * Passes the taskbar's visibility to the status bar window of the single bar
 * ([PcSingleBar.reportTaskbarHidden]), so the two halves of the bar hide and show together, each
 * display's on its own (#486). The window manager reports it for the navigation bar window, also
 * while the bars show for a moment over a fullscreen app. Launcher3's own stash state is not it: a
 * desktop window going fullscreen never stashes the taskbar. The taskbar's auto hide is followed by
 * each status window for its own display (StatusBarWindowControllerImpl): each display has its own
 * auto hide, and the hide button turns it on and off without a restart (#298). The keyguard hides
 * every status window: the taskbar only hides its icons under it, and its window stays shown.
 */
@SysUISingleton
class PcSingleBarTaskbarStartable
@Inject
constructor(
    @Application private val context: Context,
    private val commandQueue: CommandQueue,
    private val keyguardStateController: KeyguardStateController,
) : CoreStartable, CommandQueue.Callbacks, KeyguardStateController.Callback {

    override fun start() {
        if (!PcSingleBar.isEnabled(context)) return
        commandQueue.addCallback(this)
        keyguardStateController.addCallback(this)
        onKeyguardShowingChanged()
    }

    override fun onKeyguardShowingChanged() {
        PcSingleBar.reportKeyguardShowing(keyguardStateController.isShowing)
    }

    override fun setWindowState(displayId: Int, window: Int, state: Int) {
        if (window != StatusBarManager.WINDOW_NAVIGATION_BAR) return
        PcSingleBar.reportTaskbarHidden(displayId, state != StatusBarManager.WINDOW_STATE_SHOWING)
    }
}
