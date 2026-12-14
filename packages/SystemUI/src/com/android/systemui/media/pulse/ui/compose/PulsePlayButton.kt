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

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R

/**
 * The play button of the player: a pill with a pause sign while playing, a circle with a play sign
 * while paused. The shape and the sign morph into each other (Compose animations, which follow the
 * animator duration scale).
 */
@Composable
fun PulsePlayButton(
    isPlaying: Boolean,
    containerColor: Color,
    contentColor: Color,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val width by animateDpAsState(if (isPlaying) 68.dp else 52.dp, label = "PulsePlay.width")
    val corner by animateDpAsState(if (isPlaying) 20.dp else 26.dp, label = "PulsePlay.corner")
    val pause by animateFloatAsState(if (isPlaying) 1f else 0f, label = "PulsePlay.morph")
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(corner)
    val description =
        stringResource(
            if (isPlaying) R.string.controls_media_button_pause
            else R.string.controls_media_button_play
        )
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .size(width = width, height = 52.dp)
                .alpha(if (onClick == null) 0.5f else 1f)
                .clip(shape)
                .background(
                    if (isHovered) lerp(containerColor, contentColor, 0.08f) else containerColor
                )
                .clickable(
                    enabled = onClick != null,
                    interactionSource = interactionSource,
                    indication = ripple(color = contentColor),
                    role = Role.Button,
                    onClick = { onClick?.invoke() },
                )
                .semantics { contentDescription = description },
    ) {
        val path = remember { Path() }
        Canvas(Modifier.size(24.dp)) { drawPlayPause(path, pause, contentColor) }
    }
}

/**
 * Draws the play sign ([pause] 0) or the pause sign ([pause] 1), or a shape between them, in a 24
 * by 24 box: each bar of the pause sign turns into one half of the play triangle.
 */
private fun DrawScope.drawPlayPause(path: Path, pause: Float, color: Color) {
    val unit = size.minDimension / 24f
    path.reset()
    for (half in 0..1) {
        val play = PLAY_HALVES[half]
        val bar = PAUSE_BARS[half]
        for (corner in 0..3) {
            val x = (play[corner * 2] + (bar[corner * 2] - play[corner * 2]) * pause) * unit
            val y =
                (play[corner * 2 + 1] + (bar[corner * 2 + 1] - play[corner * 2 + 1]) * pause) * unit
            if (corner == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
    drawPath(path, color)
}

// Corners (x, y) of each shape, clockwise from the top left, in a 24 by 24 box. The play triangle
// (8,5.5) (19.5,12) (8,18.5) is cut in two at x 13.75: a quad and a triangle with a doubled point.
private val PLAY_HALVES =
    arrayOf(
        floatArrayOf(8f, 5.5f, 13.75f, 8.75f, 13.75f, 15.25f, 8f, 18.5f),
        floatArrayOf(13.75f, 8.75f, 19.5f, 12f, 19.5f, 12f, 13.75f, 15.25f),
    )

private val PAUSE_BARS =
    arrayOf(
        floatArrayOf(6f, 5f, 10.2f, 5f, 10.2f, 19f, 6f, 19f),
        floatArrayOf(13.8f, 5f, 18f, 5f, 18f, 19f, 13.8f, 19f),
    )
