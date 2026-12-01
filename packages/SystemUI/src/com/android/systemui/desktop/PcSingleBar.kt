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
import android.graphics.RectF
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import java.util.WeakHashMap

/**
 * The single bar layout of a PC (Settings.Secure pc_single_bar): no bar at the top, the status
 * bar's contents sit at the bottom right end of the taskbar and the shade opens from there. Read
 * once per process: SystemUI restarts when the setting changes ([PcSingleBarRestartStartable]).
 */
object PcSingleBar {
    const val SETTING = "pc_single_bar"

    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            SETTING,
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    private val widthListeners = WeakHashMap<View, (Int) -> Unit>()

    /**
     * The status bar window of the single bar is as wide as its contents want to be. Its contents
     * are measured within the window's width, so they cannot tell it they need more: they report
     * the width they want here, and the window controller (listening on the window's root view)
     * resizes the window. Main thread only.
     */
    @JvmStatic
    fun setContentWidthListener(root: View, listener: ((Int) -> Unit)?) {
        if (listener == null) widthListeners.remove(root) else widthListeners[root] = listener
    }

    @JvmStatic
    fun reportContentWidth(view: View, width: Int) {
        widthListeners[view.rootView]?.invoke(width)
    }

    private val taskbarStashListeners = mutableListOf<(Boolean) -> Unit>()

    /** Whether Launcher3 has stashed the taskbar, as it last reported. */
    var isTaskbarStashed = false
        private set

    /**
     * The status bar window of the single bar sits on the taskbar's right end, but the launcher
     * stashes the taskbar by itself: for a fullscreen task on a touch screen, the transient taskbar
     * goes away and the status bar window stayed, alone over the app (device #54). The window
     * follows the stash state reported here ([PcSingleBarTaskbarStartable]). Main thread only.
     */
    @JvmStatic
    fun addTaskbarStashListener(listener: (Boolean) -> Unit) {
        taskbarStashListeners += listener
        listener(isTaskbarStashed)
    }

    @JvmStatic
    fun reportTaskbarStashed(stashed: Boolean) {
        if (stashed == isTaskbarStashed) return
        isTaskbarStashed = stashed
        taskbarStashListeners.forEach { it(stashed) }
    }

    /**
     * [bounds], measured in the window of [view], moved to the screen: the status bar window of
     * the single bar is not at the screen's top left corner.
     */
    fun toScreen(view: View, bounds: RectF): RectF {
        val origin = IntArray(2).also(view::getLocationOnScreen)
        return RectF(bounds).apply { offset(origin[0].toFloat(), origin[1].toFloat()) }
    }
}
