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

package com.android.systemui.media.pulse.ui.model

import android.media.session.MediaSession
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon

/** The colors a session's player takes from its art. */
@Immutable
data class PulseColors(val accent: Color, val onAccent: Color, val secondary: Color)

/** A button of the player: its icon (with its description) and what a click does. */
@Immutable
data class PulseAction(val icon: Icon, val onClick: () -> Unit)

/**
 * One media session as the PC's media player (Pulse) shows it: from the media pipeline when the
 * app posts a media notification, else straight from its media session (a video in the
 * foreground posts none).
 */
@Immutable
data class PulseSession(
    val key: Any,
    val appName: String,
    val appIcon: Icon?,
    val art: Icon?,
    /** Null without art (or before its colors were read): the player takes the theme's. */
    val colors: PulseColors?,
    val title: String,
    val subtitle: String,
    val isPlaying: Boolean,
    /** Where playback was at [positionAtMs] (SystemClock.elapsedRealtime), moving at [speed]. */
    val positionMs: Long,
    val positionAtMs: Long?,
    val speed: Float,
    /** 0 when the session has no duration: the player then shows no progress line. */
    val durationMs: Long,
    val outputName: CharSequence?,
    val outputIcon: Icon?,
    val onOutputClick: (() -> Unit)?,
    val onPlayPause: (() -> Unit)?,
    val previous: PulseAction?,
    val next: PulseAction?,
    /** Extra buttons of the app (shuffle, repeat, like), at the start and the end of the row. */
    val leading: PulseAction?,
    val trailing: PulseAction?,
    /** Null when the session cannot seek. */
    val onSeek: ((Long) -> Unit)?,
    val onOpen: ((Expandable) -> Unit)?,
    /** Ends the session (stops what plays); the player's small close button. */
    val onClose: (() -> Unit)?,
    /** For the queue, read from the session while the player is shown. */
    val token: MediaSession.Token?,
)

/** An item of a session's queue, after what plays now. */
@Immutable
data class PulseQueueItem(
    val id: Long,
    val title: CharSequence,
    val subtitle: CharSequence?,
    val art: android.graphics.Bitmap?,
    /** 0 when the app does not tell. */
    val durationMs: Long,
)
