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
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The options of the PC's bar that live next to the single bar (Settings > System): the media chip
 * and the classic layout. All are Settings.Secure integers of the current user.
 */
object PcBarSettings {
    /** The media player chip (and its popup) on the bar. On when unset. */
    const val MEDIA_CHIP = "pc_media_chip"

    /**
     * The classic layout of the single bar: the apps button and the icons start at the left edge,
     * the status contents sit before the 3 navigation buttons at the right end. Off when unset.
     */
    const val CLASSIC_BAR = "pc_classic_bar"

    /**
     * Auto hide of the bars: the taskbar (and the top bar of the two bars layout) hide until the
     * pointer reaches the screen edge, and reserve no space while hidden. Off when unset.
     */
    const val AUTO_HIDE = "pc_bar_autohide"

    /**
     * Settings.System, written by the launcher's taskbar while auto hide is on: 1 while the taskbar
     * is shown over the apps, 0 while it is hidden. The status window of the single bar follows it.
     */
    const val BAR_REVEALED = "pc_bar_revealed"

    /**
     * Settings.System, written by the launcher's taskbar: width in pixels of the 3 navigation
     * buttons with the space after them, measured where they are laid out. The classic layout puts
     * the status window right before them.
     */
    const val NAV_WIDTH_PX = "pc_nav_width_px"

    /**
     * Settings.Secure, written by SystemUI: width in pixels of the status window in the classic
     * layout. The taskbar keeps its app icons out of that area.
     */
    const val STATUS_WIDTH_PX = "pc_status_width_px"

    @JvmStatic
    fun readNavWidthPx(context: Context): Int =
        Settings.System.getIntForUser(
            context.contentResolver,
            NAV_WIDTH_PX,
            0,
            UserHandle.USER_CURRENT,
        )

    @JvmStatic
    fun writeStatusWidthPx(context: Context, width: Int) {
        Settings.Secure.putIntForUser(
            context.contentResolver,
            STATUS_WIDTH_PX,
            width,
            UserHandle.USER_CURRENT,
        )
    }

    private fun read(context: Context, name: String, default: Int): Boolean =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            name,
            default,
            UserHandle.USER_CURRENT,
        ) != 0

    @JvmStatic fun isMediaChipEnabled(context: Context): Boolean = read(context, MEDIA_CHIP, 1)

    @JvmStatic fun isAutoHide(context: Context): Boolean = read(context, AUTO_HIDE, 0)

    @JvmStatic
    fun isBarRevealed(context: Context): Boolean =
        Settings.System.getIntForUser(
            context.contentResolver,
            BAR_REVEALED,
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    /** The classic layout is part of the single bar: without it the option does nothing. */
    @JvmStatic
    fun isClassicBar(context: Context): Boolean =
        PcSingleBar.isEnabled(context) && read(context, CLASSIC_BAR, 0)

    /** [isMediaChipEnabled], again on every change of the setting. */
    fun mediaChipEnabled(context: Context): Flow<Boolean> =
        callbackFlow {
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(isMediaChipEnabled(context))
                        }
                    }
                context.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(MEDIA_CHIP),
                    false,
                    observer,
                    UserHandle.USER_ALL,
                )
                trySend(isMediaChipEnabled(context))
                awaitClose { context.contentResolver.unregisterContentObserver(observer) }
            }
            .conflate()
            .distinctUntilChanged()
}
