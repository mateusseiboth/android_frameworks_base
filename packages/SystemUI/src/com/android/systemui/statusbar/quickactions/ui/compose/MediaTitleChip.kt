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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.android.compose.modifiers.thenIf
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.statusbar.quickactions.shared.model.ChipEqualizer
import com.android.systemui.statusbar.quickactions.shared.model.ChipIcon
import kotlin.math.PI
import kotlin.math.cos

/**
 * The bar's media chip: a quiet rounded chip with a small equalizer in the art's tone and the
 * title of what plays on one line. While the pointer is over it, [controls] (previous, play or
 * pause, next) slide in after the title and only control the playback; a click elsewhere on the
 * chip opens the media popup. A touch has no hover: a tap opens the popup, as before.
 *
 * It never takes more than [maxWidth]: the title gets shorter first, then only the equalizer
 * stays, and below that the chip is not shown. The buttons come only where they fit: after the
 * title, in place of the title, or in place of the whole content, else not at all (the popup has
 * them).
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
    /** The playback buttons; the highlighted one is play or pause. */
    controls: List<ChipIcon> = emptyList(),
    /** The left and right, in the window, of the chip as it is at rest (without its buttons). */
    onRestPlaced: (left: Float, right: Float) -> Unit = { _, _ -> },
    /** The most the chip may take, its touch area included. */
    maxWidth: Dp = Dp.Infinity,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    // The chip's width at rest: the buttons never make it narrower, so it never slides away from
    // under the pointer that brought them.
    var restWidth by remember { mutableStateOf(0.dp) }
    // Light ink means a dark bar.
    val isDark = ink.luminance() > 0.5f
    // A faint fill of the bar's ink, stronger while hovered or while the popup is open.
    val fillAlpha =
        when {
            isSelected || isHovered -> if (isDark) 0.14f else 0.11f
            else -> if (isDark) 0.08f else 0.06f
        }
    val accent = readableAccent(equalizer.accent ?: MaterialTheme.colorScheme.primary, ink)
    val wantedControlsWidth =
        controlsWidth(controls, equalizer.isPlaying).takeIf { isHovered && it > 0.dp }
    val fit = fitChip(maxWidth, wantedControlsWidth)
    val endPadding by
        animateDpAsState(
            if (fit?.showsControls == true) ControlsEndPadding else TitleEndPadding,
            SlideSpec,
        )
    val shape = RoundedCornerShape(ChipCornerRadius)
    val description = contentDescription?.load()
    val density = LocalDensity.current
    // No room even for the equalizer: nothing, rather than a chip over the taskbar's icons.
    if (fit == null) return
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
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.height(ChipHeight)
                    .thenIf(isHovered) { Modifier.widthIn(min = restWidth) }
                    .onSizeChanged { size ->
                        if (!isHovered) restWidth = with(density) { size.width.toDp() }
                    }
                    .clip(shape)
                    .background(ink.copy(alpha = fillAlpha), shape)
                    .indication(interactionSource, ripple(color = ink))
                    .padding(start = ChipStartPadding, end = endPadding),
        ) {
            if (fit.showsEqualizer) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(TitleGap),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.widthIn(max = fit.titleRowMaxWidth).onGloballyPositioned {
                            coordinates ->
                            if (isHovered) return@onGloballyPositioned
                            val bounds = coordinates.boundsInWindow()
                            with(density) {
                                onRestPlaced(
                                    bounds.left - ChipStartPadding.toPx(),
                                    bounds.right + TitleEndPadding.toPx(),
                                )
                            }
                        },
                ) {
                    Equalizer(color = accent, isPlaying = equalizer.isPlaying)
                    if (fit.showsTitle) {
                        ChipTitle(
                            text = title,
                            color = ink,
                            isHovered = isHovered,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = fit.showsControls,
                enter = expandHorizontally(SlideSpecInt, Alignment.Start) + fadeIn(),
                exit = shrinkHorizontally(SlideSpecInt, Alignment.Start) + fadeOut(),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ControlsSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = ControlsStartPadding),
                ) {
                    controls.forEach { control ->
                        ControlButton(
                            control = control,
                            ink = ink,
                            accent = accent,
                            isPlaying = equalizer.isPlaying,
                        )
                    }
                }
            }
        }
    }
}

/** What of the chip is shown: its equalizer, its title (in a row this wide at most), its buttons. */
private class ChipFit(
    val showsEqualizer: Boolean,
    val showsTitle: Boolean,
    val showsControls: Boolean,
    val titleRowMaxWidth: Dp,
)

/**
 * What fits in [maxWidth]: with the buttons ([controlsWidth], null while they are not wanted) if
 * they fit at all, else the chip at rest; null when not even the equalizer fits.
 */
private fun fitChip(maxWidth: Dp, controlsWidth: Dp?): ChipFit? {
    if (maxWidth < MinChipWidth) return null
    val withControls =
        controlsWidth?.let {
            fitContent(maxWidth - ChipStartPadding - ControlsEndPadding - it, showsControls = true)
        }
    return withControls
        ?: fitContent(maxWidth - ChipStartPadding - TitleEndPadding, showsControls = false)
}

/** The content before the buttons in [room]: the title while it can be read, then the equalizer. */
private fun fitContent(room: Dp, showsControls: Boolean): ChipFit? =
    when {
        room >= EqWidth + TitleGap + MinTitleWidth ->
            ChipFit(true, true, showsControls, minOf(TitleMaxWidth, room))
        room >= EqWidth -> ChipFit(true, false, showsControls, EqWidth)
        showsControls && room >= 0.dp -> ChipFit(false, false, true, 0.dp)
        else -> null
    }

/** How wide the buttons are, with the room before them; 0 without any. */
private fun controlsWidth(controls: List<ChipIcon>, isPlaying: Boolean): Dp {
    val shown = controls.filter { it.onClick != null }
    if (shown.isEmpty()) return 0.dp
    val pill = if (isPlaying && shown.any { it.isHighlighted }) PillWidth - ButtonSize else 0.dp
    return ControlsStartPadding + ButtonSize * shown.size + ControlsSpacing * (shown.size - 1) + pill
}

/**
 * One playback button. Play or pause is filled with the art's tone and, like the Pulse player's,
 * is a circle when paused and a wider rounded pill while playing; the others are plain icons with
 * a faint fill under the pointer.
 */
@Composable
private fun ControlButton(control: ChipIcon, ink: Color, accent: Color, isPlaying: Boolean) {
    val onClick = control.onClick ?: return
    val isMain = control.isHighlighted
    val isPill = isMain && isPlaying
    val width by animateDpAsState(if (isPill) PillWidth else ButtonSize, MorphSpec)
    val corner by animateDpAsState(if (isPill) PillCornerRadius else ButtonSize / 2, MorphSpec)
    val shape = RoundedCornerShape(corner)
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val background =
        when {
            isMain -> if (isHovered) lerp(accent, ink, 0.12f) else accent
            isHovered -> ink.copy(alpha = 0.14f)
            else -> Color.Transparent
        }
    val tint = if (isMain) contentOn(accent) else ink
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(width = width, height = ButtonSize)
                .clip(shape)
                .background(background, shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = tint),
                    role = Role.Button,
                    onClick = onClick,
                ),
    ) {
        Icon(icon = control.icon, tint = tint, modifier = Modifier.size(ButtonIconSize))
    }
}

/** Black or white, whichever reads on [background]. */
private fun contentOn(background: Color): Color =
    if (background.luminance() > 0.4f) Color.Black.copy(alpha = 0.87f) else Color.White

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
private val ChipStartPadding = 8.dp
private val TitleEndPadding = 10.dp
private val ControlsEndPadding = 2.dp
/** The chip at rest is 128 dp wide at most, its paddings included. */
private val TitleMaxWidth = 128.dp - ChipStartPadding - TitleEndPadding
private val TitleGap = 8.dp
private val MinTitleWidth = 32.dp
/** The chip's touch area is never narrower ([minimumInteractiveComponentSize]). */
private val MinChipWidth = 48.dp
private val ControlsStartPadding = 6.dp
private val ControlsSpacing = 2.dp

private val ButtonSize = 24.dp
private val ButtonIconSize = 16.dp
private val PillWidth = 34.dp
private val PillCornerRadius = 8.dp
private val SlideSpec = tween<Dp>(durationMillis = 250)
private val SlideSpecInt = tween<IntSize>(durationMillis = 250)
private val MorphSpec = spring<Dp>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

private val EqBarWidth = 3.dp
private val EqBarGap = 2.dp
private val EqHeight = 14.dp
private val EqWidth = EqBarWidth * 4 + EqBarGap * 3
private const val EQ_PERIOD_MS = 1000f
private const val EQ_MIN = 0.3f
private val EQ_DELAYS = floatArrayOf(0f, 0.2f, 0.45f, 0.1f)
private val EQ_REST = floatArrayOf(0.45f, 0.8f, 0.55f, 0.65f)

private val TitleStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
