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

    /**
     * [bounds], measured in the window of [view], moved to the screen: the status bar window of
     * the single bar is not at the screen's top left corner.
     */
    fun toScreen(view: View, bounds: RectF): RectF {
        val origin = IntArray(2).also(view::getLocationOnScreen)
        return RectF(bounds).apply { offset(origin[0].toFloat(), origin[1].toFloat()) }
    }
}
