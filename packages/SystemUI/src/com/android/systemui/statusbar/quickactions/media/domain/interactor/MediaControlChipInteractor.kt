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

package com.android.systemui.statusbar.quickactions.media.domain.interactor

import android.app.WallpaperColors
import android.content.Context
import android.content.theming.ThemeStyle
import android.graphics.Bitmap
import android.media.session.MediaController
import android.media.session.MediaSession
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.desktop.PcBarSettings
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.remedia.data.model.MediaDataModel
import com.android.systemui.media.remedia.data.repository.MediaRepositoryImpl
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.monet.ColorScheme
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.media.data.ActiveMediaSessions
import com.android.systemui.statusbar.quickactions.media.shared.model.MediaControlChipModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/**
 * Interactor for managing the state of the media control chip in the status bar.
 *
 * Provides a [StateFlow] of [MediaControlChipModel] representing the current state of the media
 * control chip. Emits a new [MediaControlChipModel] when there is an active media session and the
 * corresponding user preference is found, otherwise emits null.
 *
 * This functionality is only enabled on large screen devices.
 */
@SysUISingleton
class MediaControlChipInteractor
@Inject
constructor(
    @Application private val context: Context,
    @Background private val backgroundScope: CoroutineScope,
    private val mediaRepository: MediaRepositoryImpl,
    private val activeMediaSessions: ActiveMediaSessions,
) {
    private val isEnabled = MutableStateFlow(false)
    private var lastLoggedChip: String? = null

    private val mediaControlChipModelFromCards: Flow<MediaControlChipModel?> = snapshotFlow {
        mediaRepository.currentMedia.firstOrNull { it.isActive }?.toMediaControlChipModel()
    }

    /**
     * The current user's active media straight from the media pipeline, playing first: the chip
     * shows as soon as something plays, also before (or without) the media cards' list, which only
     * changes through Compose snapshots.
     */
    private val mediaControlChipModelFromPipeline: Flow<MediaControlChipModel?> =
        mediaRepository.currentUserEntries.map { entries ->
            entries.values
                .filter { it.active }
                .sortedByDescending { it.isPlaying == true }
                .firstOrNull()
                ?.toMediaControlChipModel()
        }

    /** What plays without a media notification (a video in the foreground), from its session. */
    private val mediaControlChipModelFromSessions: Flow<MediaControlChipModel?> =
        activeMediaSessions.current.map { session -> session?.toMediaControlChipModel() }

    private val mediaControlChipModelForScene: Flow<MediaControlChipModel?> =
        combine(
                mediaControlChipModelFromCards,
                mediaControlChipModelFromPipeline,
                mediaControlChipModelFromSessions,
            ) { fromCards, fromPipeline, fromSessions ->
                fromCards ?: fromPipeline ?: fromSessions
            }
            .onEach { model ->
                // Only when what the chip shows changes, not on every playback update.
                val shown = "${model?.appName} \"${model?.songName}\" ${model?.playOrPause?.contentDescription}"
                if (shown == lastLoggedChip) return@onEach
                lastLoggedChip = shown
                Log.i(TAG, "chip: ${model?.appName} \"${model?.songName}\" " +
                    "(media ${mediaRepository.currentUserEntries.value.size}, " +
                    "cards ${mediaRepository.currentMedia.size}, " +
                    "session ${activeMediaSessions.current.value?.appName})")
            }

    /**
     * A flow of [MediaControlChipModel] representing the current state of the media controls chip.
     * This flow emits null when no active media is playing or when playback information is
     * unavailable. This flow is only active when [MediaControlsInComposeFlag] is disabled.
     */
    private val mediaControlChipModelLegacy = MutableStateFlow<MediaControlChipModel?>(null)

    fun updateMediaControlChipModelLegacy(mediaData: MediaData?) {
        if (!MediaControlsInComposeFlag.isEnabled) {
            mediaControlChipModelLegacy.value = mediaData?.toMediaControlChipModel()
        }
    }

    private val _mediaControlChipModel: Flow<MediaControlChipModel?> =
        if (MediaControlsInComposeFlag.isEnabled) {
            mediaControlChipModelForScene
        } else {
            mediaControlChipModelLegacy
        }

    /** The currently active [MediaControlChipModel] */
    val mediaControlChipModel: StateFlow<MediaControlChipModel?> =
        combine(_mediaControlChipModel, isEnabled, PcBarSettings.mediaChipEnabled(context)) {
                mediaControlChipModel,
                isEnabled,
                isWantedOnBar ->
                // Settings > System > Media player on the bar turns the chip and its popup off.
                if (isEnabled && isWantedOnBar) {
                    mediaControlChipModel
                } else {
                    null
                }
            }
            .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), null)

    /**
     * The media control chip may not be enabled on all form factors, so only the relevant form
     * factors should initialize the interactor. This must be called from a CoreStartable.
     */
    fun initialize() {
        isEnabled.value = true
        activeMediaSessions.start()
        Log.i(TAG, "media chip enabled")
    }

    private fun ActiveMediaSessions.Session.toMediaControlChipModel(): MediaControlChipModel {
        val controls = controller.transportControls
        val playOrPause =
            MediaAction(
                icon =
                    context.getDrawable(
                        android.R.drawable.ic_media_pause.takeIf { isPlaying }
                            ?: android.R.drawable.ic_media_play
                    ),
                action = Runnable { if (isPlaying) controls.pause() else controls.play() },
                contentDescription =
                    context.getString(
                        R.string.controls_media_button_pause.takeIf { isPlaying }
                            ?: R.string.controls_media_button_play
                    ),
                background = null,
            )
        return MediaControlChipModel.Legacy(
            appIcon = appIcon,
            appName = appName,
            songName = title,
            playOrPause = playOrPause,
            isAppIconInColor = appIcon != null,
            previous =
                sessionAction(
                    R.drawable.ic_media_prev,
                    R.string.controls_media_button_prev,
                ) {
                    controls.skipToPrevious()
                },
            next =
                sessionAction(R.drawable.ic_media_next, R.string.controls_media_button_next) {
                    controls.skipToNext()
                },
            close = Runnable { controls.stop() },
            isPlaying = isPlaying,
            accent = art?.let(::accentOf),
        )
    }

    // The last art and its tone: a session reports often (each position), its art rarely changes.
    private var lastArt: Bitmap? = null
    private var lastAccent: Color? = null

    /**
     * The art's main tone, as the media pipeline reads it for the cards. Runs on the background
     * scope, where the sessions' flow is collected.
     */
    @Synchronized
    private fun accentOf(art: Bitmap): Color? {
        if (art === lastArt) return lastAccent
        lastArt = art
        lastAccent =
            runCatching {
                    if (art.isRecycled) return@runCatching null
                    val scheme =
                        ColorScheme(WallpaperColors.fromBitmap(art), false, ThemeStyle.CONTENT)
                            .materialScheme
                    Color(scheme.getPrimaryFixed())
                }
                .onFailure { Log.w(TAG, "tone of the art", it) }
                .getOrNull()
        return lastAccent
    }

    private fun sessionAction(iconRes: Int, descriptionRes: Int, run: () -> Unit): MediaAction =
        MediaAction(
            icon = context.getDrawable(iconRes),
            action = Runnable(run),
            contentDescription = context.getString(descriptionRes),
            background = null,
        )

    private fun MediaDataModel.toMediaControlChipModel(): MediaControlChipModel =
        MediaControlChipModel.Compose(
            appIcon = appIcon,
            appName = appName,
            songName = title,
            playOrPause = playbackStateActions?.getActionById(R.id.actionPlayPause),
            previous = playbackStateActions?.getActionById(R.id.actionPrev),
            next = playbackStateActions?.getActionById(R.id.actionNext),
            close = token?.let { stopOf(it) },
            isPlaying = state != MediaSessionState.Paused,
            accent = colorScheme?.primary,
        )

    private fun MediaData.toMediaControlChipModel(): MediaControlChipModel =
        MediaControlChipModel.Legacy(
            appIcon = appIcon,
            appName = app,
            songName = song,
            playOrPause = semanticActions?.getActionById(R.id.actionPlayPause),
            previous = semanticActions?.getActionById(R.id.actionPrev),
            next = semanticActions?.getActionById(R.id.actionNext),
            close = token?.let { stopOf(it) },
            isPlaying = isPlaying == true,
        )

    private fun stopOf(token: MediaSession.Token): Runnable = Runnable {
        MediaController(context, token).transportControls.stop()
    }
}

private const val TAG = "MediaControlChip"
