/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.media.shared.model

import androidx.compose.ui.graphics.Color
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.media.controls.shared.model.MediaAction

/** Model used to display a media control chip in the status bar. */
sealed interface MediaControlChipModel {

    val appName: String?
    val songName: CharSequence?
    val playOrPause: MediaAction?
    /** Previous and next, as the media card shows them (an app's custom action may take a slot). */
    val previous: MediaAction?
    val next: MediaAction?
    /** Stops the playback, which ends the session and takes the chip away. */
    val close: Runnable?
    /** Whether it plays now: the chip's equalizer moves only then. */
    val isPlaying: Boolean
    /** The art's main tone, for the chip's equalizer; null without art (the theme's then). */
    val accent: Color?

    data class Legacy(
        val appIcon: android.graphics.drawable.Icon?,
        override val appName: String?,
        override val songName: CharSequence?,
        override val playOrPause: MediaAction?,
        /** The app's own full color icon (a media session's), drawn untinted. */
        val isAppIconInColor: Boolean = false,
        override val previous: MediaAction? = null,
        override val next: MediaAction? = null,
        override val close: Runnable? = null,
        override val isPlaying: Boolean = false,
        override val accent: Color? = null,
    ) : MediaControlChipModel

    data class Compose(
        val appIcon: Icon,
        override val appName: String?,
        override val songName: CharSequence?,
        override val playOrPause: MediaAction?,
        override val previous: MediaAction? = null,
        override val next: MediaAction? = null,
        override val close: Runnable? = null,
        override val isPlaying: Boolean = false,
        override val accent: Color? = null,
    ) : MediaControlChipModel
}
