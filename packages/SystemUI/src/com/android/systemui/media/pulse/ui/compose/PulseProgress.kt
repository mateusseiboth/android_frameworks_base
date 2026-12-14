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

package com.android.systemui.media.pulse.ui.compose

import android.os.SystemClock
import android.text.format.DateUtils
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.android.systemui.res.R
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * The wavy progress line of the player with the elapsed time and the length under it. While
 * playing, the played part is a wave that travels; it flattens when paused (Material 3 Expressive).
 * A click or a drag on the line seeks when [onSeek] is given. The wave and the time only move while
 * the player is on screen (its lifecycle is started), and the wave follows the animator duration
 * scale: off, it stands still.
 */
@Composable
fun PulseProgress(
    positionMs: Long,
    positionAtMs: Long?,
    speed: Float,
    durationMs: Long,
    isPlaying: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    textColor: Color,
    onSeek: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // A position from the pipeline counts from when it arrived.
    val arrivedAt = remember(positionMs, positionAtMs) { SystemClock.elapsedRealtime() }
    val startedAt = positionAtMs ?: arrivedAt
    val isAdvancing = isPlaying && speed > 0f
    val isShown =
        LocalLifecycleOwner.current.lifecycle
            .currentStateAsState()
            .value
            .isAtLeast(Lifecycle.State.STARTED)

    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isAdvancing, isShown) {
        now = SystemClock.elapsedRealtime()
        if (!isAdvancing || !isShown) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) {
            // Animations are off: the wave stands still, the time moves once a second.
            while (true) {
                delay(1000)
                now = SystemClock.elapsedRealtime()
            }
        }
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis { frame ->
                phase = (phase + (frame - last) / (WAVE_PERIOD_MS * scale)) % 1f
                last = frame
                now = SystemClock.elapsedRealtime()
            }
        }
    }

    // After a seek the line stays where it was let go until the session reports the new place.
    var seekTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(positionMs) { seekTarget = null }
    var scrub by remember { mutableStateOf<Float?>(null) }

    val livePosition =
        if (isAdvancing) positionMs + ((now - startedAt) * speed).toLong() else positionMs
    val pendingSeek = seekTarget?.takeIf { now - it.second < SEEK_HOLD_MS }?.first
    val shownMs = (scrub?.let { (it * durationMs).toLong() } ?: pendingSeek ?: livePosition)
    val fraction = if (durationMs > 0) (shownMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val amplitude by
        animateDpAsState(
            if (isAdvancing && scrub == null) WaveAmplitude else 0.dp,
            label = "PulseProgress.amplitude",
        )
    val currentOnSeek by rememberUpdatedState(onSeek)
    val seekTo = { at: Float ->
        val target = (at.coerceIn(0f, 1f) * durationMs).toLong()
        seekTarget = target to SystemClock.elapsedRealtime()
        currentOnSeek?.invoke(target)
    }

    val context = LocalContext.current
    val elapsedText = formatTime(shownMs)
    val durationText = formatTime(durationMs)
    val description =
        context.getString(R.string.controls_media_seekbar_description, elapsedText, durationText)
    Column(modifier = modifier) {
        val path = remember { Path() }
        val seekModifier =
            if (onSeek == null || durationMs <= 0) {
                Modifier
            } else {
                Modifier.pointerInput(durationMs) {
                        detectTapGestures { offset -> seekTo(offset.x / size.width) }
                    }
                    .pointerInput(durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> scrub = offset.x / size.width },
                            onDragEnd = {
                                scrub?.let(seekTo)
                                scrub = null
                            },
                            onDragCancel = { scrub = null },
                        ) { change, _ ->
                            change.consume()
                            scrub = (change.position.x / size.width).coerceIn(0f, 1f)
                        }
                    }
            }
        Canvas(
            modifier =
                Modifier.fillMaxWidth()
                    .height(16.dp)
                    .then(seekModifier)
                    .semantics { contentDescription = description }
        ) {
            val strokePx = StrokeWidth.toPx()
            val center = size.height / 2f
            val start = strokePx / 2f
            val end = size.width - strokePx / 2f
            val progressX = start + (end - start) * fraction
            val gapPx = 4.dp.toPx()
            if (progressX + gapPx < end) {
                drawLine(
                    color = inactiveColor,
                    start = Offset(progressX + gapPx, center),
                    end = Offset(end, center),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
            if (fraction <= 0f) return@Canvas
            val amplitudePx = amplitude.toPx()
            val waveLengthPx = WaveLength.toPx()
            val taperPx = waveLengthPx / 2f
            path.reset()
            path.moveTo(start, center)
            var x = start
            while (x < progressX) {
                x = minOf(x + STEP_PX, progressX)
                // The wave shrinks to the line over its last half wave length.
                val taper = ((progressX - x) / taperPx).coerceIn(0f, 1f)
                val angle = 2f * PI.toFloat() * ((x - start) / waveLengthPx - phase)
                path.lineTo(x, center + amplitudePx * taper * sin(angle))
            }
            drawPath(path, activeColor, style = Stroke(width = strokePx, cap = StrokeCap.Round))
        }
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = elapsedText, color = textColor, style = TimeStyle)
            Text(text = durationText, color = textColor, style = TimeStyle)
        }
    }
}

private fun formatTime(ms: Long): String = DateUtils.formatElapsedTime(ms.coerceAtLeast(0L) / 1000)

private val WaveLength = 28.dp
private val WaveAmplitude = 3.dp
private val StrokeWidth = 3.dp

/** Time for the wave to travel one wave length, at an animator duration scale of 1. */
private const val WAVE_PERIOD_MS = 2400f

/** Distance between the points of the wave, in pixels. */
private const val STEP_PX = 2f

/** How long the line waits at a seek for the session to report it. */
private const val SEEK_HOLD_MS = 2000L

private val TimeStyle = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum")
