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
import com.android.systemui.settings.UserTracker
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * The status bar window and the shade are built once for the layout in use. When the user changes
 * the single bar setting, its classic layout or the auto hide, SystemUI ends its process and the system starts it again with the new
 * layout. The same when another user, with another value, takes the screen: SystemUI starts on the
 * login screen (headless system user), before the person whose setting counts signs in. After the
 * restart it starts with that person's value, so it does not loop.
 */
@SysUISingleton
class PcSingleBarRestartStartable
@Inject
constructor(
    @Application private val context: Context,
    @Main private val handler: Handler,
    @Main private val mainExecutor: Executor,
    private val userTracker: UserTracker,
) : CoreStartable {

    override fun start() {
        val startedWith = layout()
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    if (layout() == startedWith) return
                    Process.killProcess(Process.myPid())
                }
            }
        listOf(PcSingleBar.SETTING, PcBarSettings.CLASSIC_BAR, PcBarSettings.AUTO_HIDE).forEach {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(it),
                false,
                observer,
                UserHandle.USER_ALL,
            )
        }
        // UserTracker keeps its callbacks weakly: this one lives in a field.
        userCallback =
            object : UserTracker.Callback {
                override fun onUserChanged(newUser: Int, userContext: Context) {
                    if (layout() == startedWith) return
                    Process.killProcess(Process.myPid())
                }
            }
        userTracker.addCallback(userCallback!!, mainExecutor)
    }

    /** The options that shape the bar's window: the single bar, its classic layout and auto hide. */
    private fun layout() =
        Triple(
            PcSingleBar.isEnabled(context),
            PcBarSettings.isClassicBar(context),
            PcBarSettings.isAutoHide(context),
        )

    private var userCallback: UserTracker.Callback? = null
}
