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

package com.android.systemui.statusbar.quickactions.ui.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.android.compose.modifiers.thenIf
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.ui.compose.load
import com.android.systemui.statusbar.quickactions.shared.model.ChipEqualizer
import kotlin.math.PI
import kotlin.math.cos

/**
 * The bar's media chip: a quiet rounded chip with a small equalizer in the art's tone and the
 * title of what plays on one line. No buttons: a click opens the media popup, which has them.
 */
@Composable
fun MediaTitleChip(
    title: String,
    equalizer: ChipEqualizer,
    /** The bar's ink: the title's color, and the fill's at a low alpha. */
    ink: Color,
    isSelected: Boolean,
    contentDescription: ContentDescription?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    // Light ink means a dark bar.
    val isDark = ink.luminance() > 0.5f
    // A faint fill of the bar's ink, stronger while hovered or while the popup is open.
    val fillAlpha =
        when {
            isSelected || isHovered -> if (isDark) 0.14f else 0.11f
            else -> if (isDark) 0.08f else 0.06f
        }
    val shape = RoundedCornerShape(ChipCornerRadius)
    val description = contentDescription?.load()
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .semantics { description?.let { this.contentDescription = it } }
                .clickable(
                    onClick = onClick,
                    indication = null,
                    interactionSource = interactionSource,
                ),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.widthIn(max = ChipMaxWidth)
                    .height(ChipHeight)
                    .clip(shape)
                    .background(ink.copy(alpha = fillAlpha), shape)
                    .indication(interactionSource, ripple(color = ink))
                    .padding(start = 8.dp, end = 10.dp),
        ) {
            Equalizer(
                color = readableAccent(equalizer.accent ?: MaterialTheme.colorScheme.primary, ink),
                isPlaying = equalizer.isPlaying,
            )
            ChipTitle(
                text = title,
                color = ink,
                isHovered = isHovered,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/**
 * The art's tone, kept readable on the bar: the art's tones are light (made for dark cards), so on a
 * light bar the tone is taken part of the way to the bar's dark ink.
 */
private fun readableAccent(accent: Color, ink: Color): Color =
    if (ink.luminance() > 0.5f) accent else lerp(accent, ink, LIGHT_BAR_ACCENT_DARKEN)

private const val LIGHT_BAR_ACCENT_DARKEN = 0.45f

/** The title: one line, fading at its end when it does not fit, scrolling while hovered. */
@Composable
private fun ChipTitle(text: String, color: Color, isHovered: Boolean, modifier: Modifier) {
    val textMeasurer = rememberTextMeasurer()
    var hasOverflow by remember { mutableStateOf(false) }
    val overflowStyle =
        chipTextOverflowStyle(isTitleChip = true, isHovered = isHovered, hasOverflow = hasOverflow)
    Text(
        text = text,
        style = TitleStyle,
        softWrap = false,
        maxLines = 1,
        color = color,
        modifier =
            modifier
                .measureOverflow(text, TitleStyle, textMeasurer) { hasOverflow = it }
                .fadeEdges(fadeEdges = { overflowStyle.fadeEdges }, fadeLength = 12.dp)
                .thenIf(overflowStyle.isScrolling) {
                    Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                },
    )
}

/**
 * Four bars that rise and fall out of step while [isPlaying], and stand still at rest heights
 * otherwise. They move only while the bar is on screen, and follow the animator duration scale:
 * with animations off they stand still.
 */
@Composable
private fun Equalizer(color: Color, isPlaying: Boolean) {
    var phase by remember { mutableFloatStateOf(0f) }
    val isShown =
        LocalLifecycleOwner.current.lifecycle
            .currentStateAsState()
            .value
            .isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(isPlaying, isShown) {
        if (!isPlaying || !isShown) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale == 0f) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis { frame ->
                phase = (phase + (frame - last) / (EQ_PERIOD_MS * scale)) % 1f
                last = frame
            }
        }
    }
    val playing = isPlaying
    Canvas(Modifier.size(width = EqBarWidth * 4 + EqBarGap * 3, height = EqHeight)) {
        val barWidth = EqBarWidth.toPx()
        val gap = EqBarGap.toPx()
        val radius = CornerRadius(barWidth / 2f)
        for (i in 0 until 4) {
            val level =
                if (playing) {
                    // The mock's keyframes: 30% at the ends of the cycle, 100% at its middle.
                    val t = ((phase - EQ_DELAYS[i]) % 1f + 1f) % 1f
                    EQ_MIN + (1f - EQ_MIN) * (1f - cos(2f * PI.toFloat() * t)) / 2f
                } else {
                    EQ_REST[i]
                }
            val height = size.height * level
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - height),
                size = Size(barWidth, height),
                cornerRadius = radius,
            )
        }
    }
}

private val ChipHeight = 28.dp
private val ChipCornerRadius = 11.dp
private val ChipMaxWidth = 128.dp

private val EqBarWidth = 3.dp
private val EqBarGap = 2.dp
private val EqHeight = 14.dp
private const val EQ_PERIOD_MS = 1000f
private const val EQ_MIN = 0.3f
private val EQ_DELAYS = floatArrayOf(0f, 0.2f, 0.45f, 0.1f)
private val EQ_REST = floatArrayOf(0.45f, 0.8f, 0.55f, 0.65f)

private val TitleStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
