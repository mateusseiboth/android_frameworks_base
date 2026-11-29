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
import android.database.ContentObserver
import android.os.Handler
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import javax.inject.Inject

/**
 * The status bar window and the shade are built once for the layout in use. When the user changes
 * the single bar setting, SystemUI ends its process and the system starts it again with the new
 * layout.
 */
@SysUISingleton
class PcSingleBarRestartStartable
@Inject
constructor(
    @Application private val context: Context,
    @Main private val handler: Handler,
) : CoreStartable {

    override fun start() {
        val startedWith = PcSingleBar.isEnabled(context)
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    if (PcSingleBar.isEnabled(context) == startedWith) return
                    Process.killProcess(Process.myPid())
                }
            }
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(PcSingleBar.SETTING),
            false,
            observer,
            UserHandle.USER_ALL,
        )
    }
}
