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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.tray.ui.BarChip
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import com.android.systemui.volume.shared.PcSoundPanel
import kotlin.math.roundToInt

/** The stream the icon shows and changes: media, as the volume keys do. */
private const val STREAM = AudioManager.STREAM_MUSIC

/** The media volume as the icon shows it. */
private data class SoundVolume(val isMuted: Boolean, val percent: Int)

/** Up to [upToPercent] of the volume the icon shows [iconRes]. */
private class SoundLevel(val upToPercent: Int, @DrawableRes val iconRes: Int)

private val SOUND_LEVELS =
    listOf(
        SoundLevel(upToPercent = 33, iconRes = R.drawable.ic_pc_volume_low),
        SoundLevel(upToPercent = 66, iconRes = R.drawable.ic_pc_volume_medium),
        SoundLevel(upToPercent = 100, iconRes = R.drawable.ic_pc_volume_high),
    )

/**
 * The sound icon, left of the status icons, as on Windows: the glyph follows the media volume
 * (muted, low, medium, high). A click opens PcSound's Sound panel on this display, the wheel over it
 * changes the volume and the middle button mutes or unmutes. The icon takes all of these itself:
 * nothing reaches the status icons' button, so the quick settings never open with the panel.
 * Hidden without PcSound, and on the login screen (the headless system user).
 */
@Composable
fun SoundChip(areaDark: IsAreaDark, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = LocalView.current
    val (userId, unlocks) = rememberCurrentUser(context)
    if (!remember(userId, unlocks) { isSoundPanelShown(context, userId) }) return
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    if (audioManager == null) return
    val volume = rememberSoundVolume(context, audioManager)
    val wheel = remember { WheelSteps() }
    val description = describeVolume(volume)

    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = areaDark::isDarkTheme,
    ) { tint ->
        BarChip(
            description = description,
            tint = tint,
            onClick = { openSoundPanel(context, userId) },
            // The right button and a touch long press open the panel too.
            onSecondaryClick = { openSoundPanel(context, userId) },
            onMiddleClick = { adjustVolume(audioManager, AudioManager.ADJUST_TOGGLE_MUTE) },
            onScroll = { _, notchesDown ->
                wheel.add(notchesDown) { direction -> adjustVolume(audioManager, direction) }
            },
            modifier =
                modifier
                    .padding(horizontal = DesktopStatusBar.Dimensions.ElementSpacing / 2)
                    .keepGestureFromBar(view)
                    .sysuiResTag("soundIcon"),
        ) {
            // The size of the Wi-Fi and Ethernet icons next to it.
            StatusBarIcon(
                icon = Icon.Resource(resId = findVolumeIcon(volume), contentDescription = null),
                tint = tint,
                iconHeightDp = dimensionResource(R.dimen.status_bar_wifi_signal_size),
            )
        }
    }
}

private fun isSoundPanelShown(context: Context, userId: Int): Boolean {
    if (UserManager.isHeadlessSystemUserMode() && userId == UserHandle.USER_SYSTEM) return false
    return PcSoundPanel.isAvailable(context)
}

/** The media volume, read again whenever a volume, a mute or the output changes. */
@Composable
private fun rememberSoundVolume(context: Context, audioManager: AudioManager): SoundVolume {
    var volume by remember(audioManager) { mutableStateOf(readVolume(audioManager)) }
    DisposableEffect(context, audioManager) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    volume = readVolume(audioManager)
                }
            }
        val filter = IntentFilter(AudioManager.VOLUME_CHANGED_ACTION)
        filter.addAction(AudioManager.STREAM_MUTE_CHANGED_ACTION)
        filter.addAction(AudioManager.STREAM_DEVICES_CHANGED_ACTION)
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        volume = readVolume(audioManager)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return volume
}

private fun readVolume(audioManager: AudioManager): SoundVolume {
    val min = audioManager.getStreamMinVolume(STREAM)
    val range = (audioManager.getStreamMaxVolume(STREAM) - min).coerceAtLeast(1)
    val level = audioManager.getStreamVolume(STREAM) - min
    val percent = (level * 100f / range).roundToInt().coerceIn(0, 100)
    return SoundVolume(isMuted = audioManager.isStreamMute(STREAM) || level <= 0, percent = percent)
}

@DrawableRes
private fun findVolumeIcon(volume: SoundVolume): Int {
    if (volume.isMuted) return R.drawable.ic_pc_volume_muted
    return SOUND_LEVELS.first { volume.percent <= it.upToPercent }.iconRes
}

/** The tooltip and the content description: the level, or muted. */
@Composable
private fun describeVolume(volume: SoundVolume): String =
    when {
        volume.isMuted -> stringResource(R.string.pc_status_sound_muted)
        else -> stringResource(R.string.pc_status_sound_level, volume.percent)
    }

/** One step of the media volume, showing the volume dialog as the volume keys do. */
private fun adjustVolume(audioManager: AudioManager, direction: Int) {
    audioManager.adjustStreamVolume(STREAM, direction, AudioManager.FLAG_SHOW_UI)
}

/**
 * Wheel notches to volume steps, up for louder. A touchpad sends fractions of a notch, which add up
 * to whole steps.
 */
private class WheelSteps {
    private var pending = 0f

    fun add(notchesDown: Float, step: (direction: Int) -> Unit) {
        pending += notchesDown
        while (pending >= 1f) {
            pending -= 1f
            step(AudioManager.ADJUST_LOWER)
        }
        while (pending <= -1f) {
            pending += 1f
            step(AudioManager.ADJUST_RAISE)
        }
    }
}

/**
 * Opens PcSound's panel as the person's user on this display. It has no anchor to take, so it
 * places itself.
 */
private fun openSoundPanel(context: Context, userId: Int) {
    val options = ActivityOptions.makeBasic().setLaunchDisplayId(context.displayId).toBundle()
    try {
        context.startActivityAsUser(PcSoundPanel.buildIntent(), options, UserHandle.of(userId))
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Sound panel not found", e)
    }
}

/**
 * A press on the icon keeps its whole gesture on the icon: the top bar forwards a drag to the shade
 * (forwardDragAndSwipeToShadeRootView) and the single bar opens a panel on a swipe up
 * (detectSwipeUp), and both leave a claimed gesture alone, so a drag that starts on the icon pulls
 * nothing. The views above the bar are kept from intercepting it too. Only watched, never consumed:
 * the icon's own handlers take the press.
 */
private fun Modifier.keepGestureFromBar(view: View): Modifier =
    pointerInput(view) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            StatusBarGestureClaim.claim(currentEvent.motionEvent?.downTime)
            view.parent?.requestDisallowInterceptTouchEvent(true)
        }
    }

private const val TAG = "SoundChip"
