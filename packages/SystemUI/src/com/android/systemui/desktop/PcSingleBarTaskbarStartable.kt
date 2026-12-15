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
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.statusbar.CommandQueue
import javax.inject.Inject

/**
 * Passes the taskbar's visibility to the status bar window of the single bar
 * ([PcSingleBar.reportTaskbarHidden]), so the two halves of the bar hide and show together. The
 * window manager reports it for the navigation bar window, also while the bars show for a moment
 * over a fullscreen app. Launcher3's own stash state is not it: a desktop window going fullscreen
 * never stashes the taskbar.
 */
@SysUISingleton
class PcSingleBarTaskbarStartable
@Inject
constructor(
    @Application private val context: Context,
    private val commandQueue: CommandQueue,
) : CoreStartable, CommandQueue.Callbacks {

    override fun start() {
        if (!PcSingleBar.isEnabled(context)) return
        commandQueue.addCallback(this)
        followAutoHide()
    }

    /**
     * With the taskbar's auto hide on, the taskbar says through Settings.System when it is shown
     * over the apps (PcBarSettings.BAR_REVEALED): this half of the bar shows and hides with it. The
     * status windows take the state while they are attached (StatusBarWindowControllerImpl). The
     * auto hide itself is followed too: the taskbar's hide button turns it on and off, and SystemUI
     * no longer restarts for it (#298).
     */
    private fun followAutoHide() {
        val report = {
            PcSingleBar.reportAutoHidden(
                PcBarSettings.isTaskbarAutoHide(context) && !PcBarSettings.isBarRevealed(context)
            )
        }
        report()
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = report()
            }
        listOf(
                Settings.System.getUriFor(PcBarSettings.BAR_REVEALED),
                Settings.Secure.getUriFor(PcBarSettings.TASKBAR_AUTO_HIDE),
            )
            .forEach {
                context.contentResolver.registerContentObserver(
                    it,
                    false,
                    observer,
                    UserHandle.USER_ALL,
                )
            }
    }

    override fun setWindowState(displayId: Int, window: Int, state: Int) {
        if (displayId != context.displayId) return
        if (window != StatusBarManager.WINDOW_NAVIGATION_BAR) return
        PcSingleBar.reportTaskbarHidden(state != StatusBarManager.WINDOW_STATE_SHOWING)
    }
}
