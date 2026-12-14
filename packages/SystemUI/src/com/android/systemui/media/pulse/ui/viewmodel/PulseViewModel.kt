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

package com.android.systemui.media.pulse.ui.viewmodel

import android.app.WallpaperColors
import android.content.Context
import android.content.theming.ThemeStyle
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.media.pulse.ui.model.PulseAction
import com.android.systemui.media.pulse.ui.model.PulseColors
import com.android.systemui.media.pulse.ui.model.PulseSession
import com.android.systemui.media.remedia.domain.interactor.MediaInteractor
import com.android.systemui.media.remedia.domain.model.MediaActionModel
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.monet.ColorScheme
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.media.data.ActiveMediaSessions
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * The sessions of the PC's media player (Pulse), the one the bar's media chip opens and the one in
 * quick settings. Sessions of the media pipeline (apps with a media notification) come first, with
 * the colors the pipeline took from their art; then the sessions that play without a notification
 * (a video in the foreground), whose art colors are read here.
 */
class PulseViewModel
@AssistedInject
constructor(
    private val interactor: MediaInteractor,
    private val activeMediaSessions: ActiveMediaSessions,
    private val activityStarter: ActivityStarter,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Assisted private val context: Context,
) : HydratedActivatable() {

    private val looseSessions: List<ActiveMediaSessions.Session> by
        activeMediaSessions.all.hydratedStateOf()

    /** Colors read from the art of the sessions without a media notification. */
    private val looseColors = mutableStateMapOf<Bitmap, PulseColors>()

    /**
     * Drawables made once per icon or art, so the player does not get a new image on each update.
     * Only those of the sessions that play now are kept.
     */
    private val drawables = HashMap<Any, Icon.Loaded>()

    private var selectedKey: Any? by mutableStateOf(null)

    /** The sessions, the one that plays first. */
    val sessions: List<PulseSession> by derivedStateOf {
        val pipeline = interactor.sessions.filter { it.isActive }
        val tokens = pipeline.mapNotNull { it.token }.toSet()
        val packages = pipeline.map { it.packageName }.toSet()
        pipeline.map(::toPulseSession) +
            looseSessions
                .filter {
                    it.controller.sessionToken !in tokens && it.controller.packageName !in packages
                }
                .map(::toPulseSession)
    }

    /** The session shown: the one picked with the dots while it lasts, else the first. */
    val selectedIndex: Int by derivedStateOf {
        sessions.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    }

    val selected: PulseSession?
        get() = sessions.getOrNull(selectedIndex)

    fun onSessionSelected(index: Int) {
        selectedKey = sessions.getOrNull(index)?.key
    }

    /** The queue of the session with [token], read off the main thread. */
    fun createQueue(token: MediaSession.Token?): PulseQueue =
        PulseQueue(context, token, backgroundDispatcher)

    override suspend fun onActivated() {
        activeMediaSessions.all.collect(::readLooseColors)
    }

    private suspend fun readLooseColors(sessions: List<ActiveMediaSessions.Session>) {
        val arts = sessions.mapNotNull { it.art }.toSet()
        drawables.keys.retainAll(arts + sessions.mapNotNull { it.appIcon }.toSet())
        (looseColors.keys - arts).forEach { looseColors.remove(it) }
        arts
            .filter { it !in looseColors }
            .forEach { art ->
                withContext(backgroundDispatcher) { readArtColors(art) }
                    ?.let { looseColors[art] = it }
            }
    }

    /** The art's tones as the media pipeline reads them (MediaRepository.getScheme). */
    private fun readArtColors(art: Bitmap): PulseColors? =
        runCatching {
                if (art.isRecycled) return null
                val scheme =
                    ColorScheme(WallpaperColors.fromBitmap(art), false, ThemeStyle.CONTENT)
                        .materialScheme
                PulseColors(
                    accent = Color(scheme.getPrimaryFixed()),
                    onAccent = Color(scheme.getOnPrimaryFixed()),
                    secondary = Color(scheme.getTertiary()),
                )
            }
            .onFailure { Log.w(TAG, "colors of the art", it) }
            .getOrNull()

    private fun toPulseSession(session: MediaSessionModel): PulseSession =
        PulseSession(
            key = session.key,
            appName = session.appName,
            appIcon = session.appIcon,
            art = session.background,
            colors =
                session.colorScheme?.let { PulseColors(it.primary, it.onPrimary, it.secondary) },
            title = session.title,
            subtitle = session.subtitle,
            isPlaying = session.state != MediaSessionState.Paused,
            positionMs = session.positionMs,
            // The pipeline reads the position again every half second: from when it arrives.
            positionAtMs = null,
            speed = if (session.state == MediaSessionState.Playing) 1f else 0f,
            durationMs = if (session.canShowSeekbar) session.durationMs else 0L,
            outputName = session.outputDevice.name,
            outputIcon = session.outputDevice.icon,
            onOutputClick = { session.outputDevice.onClick(null) },
            onPlayPause = session.playPauseAction.toPulseAction()?.onClick,
            previous = session.leftAction.toPulseAction(),
            next = session.rightAction.toPulseAction(),
            leading = session.additionalActions.getOrNull(0)?.toPulseAction(),
            trailing = session.additionalActions.getOrNull(1)?.toPulseAction(),
            onSeek =
                if (session.canBeScrubbed) {
                    { to -> interactor.seek(session.key, to) }
                } else {
                    null
                },
            onOpen = session.onClick,
            token = session.token,
        )

    private fun MediaActionModel.toPulseAction(): PulseAction? {
        val action = this as? MediaActionModel.Action ?: return null
        val onClick = action.onClick ?: return null
        return PulseAction(action.icon, onClick)
    }

    private fun toPulseSession(session: ActiveMediaSessions.Session): PulseSession {
        val controller = session.controller
        val controls = controller.transportControls
        val sessionActivity = controller.sessionActivity
        return PulseSession(
            key = controller.sessionToken,
            appName = session.appName,
            appIcon = session.appIcon?.let(::loadIcon),
            art = session.art?.let(::loadArt),
            colors = session.art?.let { looseColors[it] },
            title = session.title.toString(),
            subtitle = session.artist?.toString().orEmpty(),
            isPlaying = session.isPlaying,
            positionMs = session.positionMs,
            positionAtMs = session.positionAtMs.takeIf { it > 0L },
            speed = if (session.isPlaying) session.speed else 0f,
            durationMs = session.durationMs.coerceAtLeast(0L),
            outputName = null,
            outputIcon = null,
            onOutputClick = null,
            onPlayPause = { if (session.isPlaying) controls.pause() else controls.play() },
            previous =
                PulseAction(
                        icon(R.drawable.ic_media_prev, R.string.controls_media_button_prev),
                        controls::skipToPrevious,
                    )
                    .takeIf { session.allows(PlaybackState.ACTION_SKIP_TO_PREVIOUS) },
            next =
                PulseAction(
                        icon(R.drawable.ic_media_next, R.string.controls_media_button_next),
                        controls::skipToNext,
                    )
                    .takeIf { session.allows(PlaybackState.ACTION_SKIP_TO_NEXT) },
            leading = null,
            trailing =
                PulseAction(icon(R.drawable.ic_close, R.string.accessibility_desc_close)) {
                    controls.stop()
                },
            onSeek =
                if (session.actions and PlaybackState.ACTION_SEEK_TO != 0L) {
                    { to -> controls.seekTo(to) }
                } else {
                    null
                },
            onOpen =
                sessionActivity?.let { intent ->
                    { _: Expandable -> activityStarter.postStartActivityDismissingKeyguard(intent) }
                },
            token = controller.sessionToken,
        )
    }

    /** An app that tells no actions (0) gets the buttons anyway, as before. */
    private fun ActiveMediaSessions.Session.allows(action: Long): Boolean =
        actions == 0L || actions and action != 0L

    private fun icon(drawable: Int, description: Int): Icon =
        Icon.Resource(drawable, ContentDescription.Resource(description))

    private fun loadIcon(icon: android.graphics.drawable.Icon): Icon.Loaded? {
        drawables[icon]?.let {
            return it
        }
        val drawable = icon.loadDrawable(context) ?: return null
        return Icon.Loaded(drawable, contentDescription = null).also { drawables[icon] = it }
    }

    private fun loadArt(art: Bitmap): Icon.Loaded =
        drawables.getOrPut(art) {
            Icon.Loaded(BitmapDrawable(context.resources, art), contentDescription = null)
        }

    @AssistedFactory
    interface Factory {
        fun create(context: Context): PulseViewModel
    }

    private companion object {
        const val TAG = "PulseViewModel"
    }
}
