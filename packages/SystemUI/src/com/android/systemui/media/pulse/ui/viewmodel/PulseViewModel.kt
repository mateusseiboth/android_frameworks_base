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

import android.app.ActivityManager
import android.app.WallpaperColors
import android.content.Context
import android.content.Intent
import android.content.theming.ThemeStyle
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.android.settingslib.media.MediaOutputConstants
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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

    /**
     * Where media plays now (the speakers, a headset), for the sessions without a media
     * notification: the pipeline tells it for the others.
     */
    private var localOutput: LocalOutput? by mutableStateOf(null)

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
        coroutineScope {
            launch { followLocalOutput() }
            activeMediaSessions.all.collect(::readLooseColors)
        }
    }

    /** Reads the media output now and again on each device change, off the main thread. */
    private suspend fun followLocalOutput() {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        val changes = Channel<Unit>(Channel.CONFLATED)
        val callback =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
                    changes.trySend(Unit)
                }

                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) {
                    changes.trySend(Unit)
                }
            }
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        try {
            changes.trySend(Unit)
            for (change in changes) {
                localOutput = withContext(backgroundDispatcher) { readLocalOutput(audioManager) }
            }
        } finally {
            audioManager.unregisterAudioDeviceCallback(callback)
        }
    }

    private fun readLocalOutput(audioManager: AudioManager): LocalOutput? =
        runCatching {
                val device =
                    audioManager.getDevicesForAttributes(MEDIA_ATTRIBUTES).firstOrNull()
                        ?: return@runCatching null
                val isHeadset = device.type in HEADSET_TYPES
                // The built-in speakers report the device's name: say what they are instead.
                val name =
                    device.name.takeIf {
                        it.isNotBlank() && device.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                        ?: context.getString(
                            if (isHeadset) R.string.pc_media_output_headphones
                            else R.string.pc_media_output_speakers
                        )
                LocalOutput(
                    name = name,
                    icon =
                        Icon.Resource(
                            if (isHeadset) R.drawable.pc_media_output_headphones
                            else R.drawable.pc_media_output_speaker,
                            contentDescription = null,
                        ),
                )
            }
            .onFailure { Log.w(TAG, "media output", it) }
            .getOrNull()

    /** The output switcher for [packageName]'s session, as the media card opens it. */
    private fun showOutputSwitcher(packageName: String, token: MediaSession.Token) {
        context.sendBroadcast(
            Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG)
                .setPackage(context.packageName)
                .putExtra(MediaOutputConstants.EXTRA_PACKAGE_NAME, packageName)
                .putExtra(
                    MediaOutputConstants.EXTRA_USER_HANDLE,
                    UserHandle.of(ActivityManager.getCurrentUser()),
                )
                .putExtra(MediaOutputConstants.KEY_MEDIA_SESSION_TOKEN, token)
        )
    }

    /** Stops what the session with [token] plays, which ends it. */
    private fun stop(token: MediaSession.Token) {
        runCatching { MediaController(context, token).transportControls.stop() }
            .onFailure { Log.w(TAG, "stop the session", it) }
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
            // The pipeline may name no output (nothing routed yet): the media output then.
            outputName = session.outputDevice.name?.takeIf { it.isNotBlank() } ?: localOutput?.name,
            outputIcon =
                session.outputDevice.icon.takeIf { !session.outputDevice.name.isNullOrBlank() }
                    ?: localOutput?.icon,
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
            onClose = closeOf(session),
            token = session.token,
        )

    private fun closeOf(session: MediaSessionModel): (() -> Unit)? {
        val token = session.token
        if (token != null) return { stop(token) }
        if (!session.canBeHidden) return null
        return { interactor.hide(session.key, 0L, true) }
    }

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
            outputName = localOutput?.name,
            outputIcon = localOutput?.icon,
            onOutputClick = {
                showOutputSwitcher(controller.packageName, controller.sessionToken)
            },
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
            trailing = null,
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
            onClose = { controls.stop() },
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

    /** The output a session without a media notification plays on. */
    private data class LocalOutput(val name: String, val icon: Icon)

    private companion object {
        const val TAG = "PulseViewModel"

        val MEDIA_ATTRIBUTES: AudioAttributes =
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()

        val HEADSET_TYPES =
            setOf(
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_BROADCAST,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_HEARING_AID,
            )
    }
}
