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

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.compose.animation.Expandable
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.asImageBitmap
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.media.pulse.ui.model.PulseAction
import com.android.systemui.media.pulse.ui.model.PulseColors
import com.android.systemui.media.pulse.ui.model.PulseSession
import com.android.systemui.media.pulse.ui.viewmodel.PulseViewModel
import com.android.systemui.res.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The PC's media player (Pulse, design concept 2 of the owner): a card tinted from the album art,
 * dots to switch between the sessions when several play, the art with the title and the output,
 * a wavy progress line, a row of five buttons around a play button that morphs, and the next items
 * of the queue when the session has one. The bar's media chip opens it in a popup, and the
 * notifications shade shows it. Nothing
 * when no session plays. [onOpened] runs after a click on the art opened the app.
 */
@Composable
fun PulsePlayer(
    viewModel: PulseViewModel,
    modifier: Modifier = Modifier,
    onOpened: () -> Unit = {},
) {
    val sessions = viewModel.sessions
    val session = viewModel.selected ?: return
    val palette = rememberPulsePalette(session.colors)
    val queue = rememberPulseQueue(viewModel, session.token)
    var isQueueExpanded by remember(session.token) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier) {
        PulseCard(
            session = session,
            sessions = sessions,
            selectedIndex = viewModel.selectedIndex,
            onSessionSelected = viewModel::onSessionSelected,
            palette = palette,
            onOpened = onOpened,
            // The queue button shows the whole queue, or only its next items again.
            onQueueToggle =
                if (queue.items.size > PULSE_QUEUE_PEEK_ITEMS) {
                    { isQueueExpanded = !isQueueExpanded }
                } else {
                    null
                },
        )
        PulseQueuePeek(
            queue = queue,
            isExpanded = isQueueExpanded,
            onExpandedChange = { isQueueExpanded = it },
            accent = palette.accent,
            secondary = palette.secondary,
            textColor = palette.text,
            mutedColor = palette.muted,
            lineColor = palette.track,
        )
    }
}

/** The colors of the player: the art's (animated from one session to the next) and the theme's. */
@Immutable
private data class PulsePalette(
    val accent: Color,
    val onAccent: Color,
    val secondary: Color,
    val text: Color,
    val muted: Color,
    /** The unplayed line, the dots, hovered buttons (the mock's --s3). */
    val track: Color,
    /** Borders and pills (the mock's --s2). */
    val subtle: Color,
)

@Composable
private fun rememberPulsePalette(colors: PulseColors?): PulsePalette {
    val scheme = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    val accent by animateColorAsState(colors?.accent ?: scheme.primary, label = "Pulse.accent")
    val onAccent by
        animateColorAsState(colors?.onAccent ?: scheme.onPrimary, label = "Pulse.onAccent")
    val secondary by
        animateColorAsState(colors?.secondary ?: scheme.tertiary, label = "Pulse.secondary")
    val text = scheme.onSurface
    return PulsePalette(
        accent = accent,
        onAccent = onAccent,
        secondary = secondary,
        text = text,
        muted = scheme.onSurfaceVariant,
        track = text.copy(alpha = if (isDark) 0.14f else 0.11f),
        subtle = text.copy(alpha = if (isDark) 0.08f else 0.06f),
    )
}

@Composable
private fun PulseCard(
    session: PulseSession,
    sessions: List<PulseSession>,
    selectedIndex: Int,
    onSessionSelected: (Int) -> Unit,
    palette: PulsePalette,
    onOpened: () -> Unit,
    onQueueToggle: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(shape)
                .drawBehind {
                    drawRect(
                        tintBrush(
                            palette.accent.copy(alpha = 0.42f),
                            palette.secondary.copy(alpha = 0.30f),
                            size.width,
                            size.height,
                        )
                    )
                }
                .border(1.dp, palette.subtle, shape)
                .padding(16.dp)
    ) {
        Header(
            session = session,
            sessions = sessions,
            selectedIndex = selectedIndex,
            onSessionSelected = onSessionSelected,
            palette = palette,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            Art(session = session, palette = palette, onOpened = onOpened)
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = session.title,
                    color = palette.text,
                    style = TitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (session.subtitle.isNotBlank()) {
                    Text(
                        text = session.subtitle,
                        color = palette.muted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutputPill(session = session, palette = palette)
            }
        }
        if (session.durationMs > 0) {
            PulseProgress(
                positionMs = session.positionMs,
                positionAtMs = session.positionAtMs,
                speed = session.speed,
                durationMs = session.durationMs,
                isPlaying = session.isPlaying,
                activeColor = palette.accent,
                inactiveColor = palette.track,
                textColor = palette.muted,
                onSeek = session.onSeek,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        ) {
            ActionSlot(
                action = session.leading,
                placeholder = R.drawable.pc_media_shuffle,
                placeholderLabel = R.string.pc_media_shuffle,
                palette = palette,
            )
            ActionSlot(
                action = session.previous,
                placeholder = R.drawable.ic_media_prev,
                placeholderLabel = R.string.controls_media_button_prev,
                palette = palette,
            )
            PulsePlayButton(
                isPlaying = session.isPlaying,
                containerColor = palette.accent,
                contentColor = palette.onAccent,
                onClick = session.onPlayPause,
            )
            ActionSlot(
                action = session.next,
                placeholder = R.drawable.ic_media_next,
                placeholderLabel = R.string.controls_media_button_next,
                palette = palette,
            )
            ActionSlot(
                action =
                    session.trailing
                        ?: onQueueToggle?.let { toggle ->
                            PulseAction(
                                Icon.Resource(
                                    R.drawable.pc_media_queue,
                                    ContentDescription.Resource(R.string.pc_media_queue),
                                ),
                                toggle,
                            )
                        },
                placeholder = R.drawable.pc_media_queue,
                placeholderLabel = R.string.pc_media_queue,
                palette = palette,
            )
        }
    }
}

/**
 * The CSS gradient of the mock (160 degrees, from [from] at the top to [to] at the bottom) on a
 * [width] by [height] card.
 */
private fun tintBrush(from: Color, to: Color, width: Float, height: Float): Brush {
    val angle = Math.toRadians(GRADIENT_DEGREES)
    val dx = sin(angle).toFloat()
    val dy = -cos(angle).toFloat()
    val half = (abs(width * dx) + abs(height * dy)) / 2f
    val center = Offset(width / 2f, height / 2f)
    return Brush.linearGradient(
        colors = listOf(from, to),
        start = center - Offset(dx * half, dy * half),
        end = center + Offset(dx * half, dy * half),
    )
}

private const val GRADIENT_DEGREES = 160.0

/**
 * The dots of the sessions at the start (one pill for the session shown), the app and the count
 * of sessions when several play, and a small close button at the end.
 */
@Composable
private fun Header(
    session: PulseSession,
    sessions: List<PulseSession>,
    selectedIndex: Int,
    onSessionSelected: (Int) -> Unit,
    palette: PulsePalette,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sessions.forEachIndexed { index, item ->
                SessionDot(
                    isSelected = index == selectedIndex,
                    description = stringResource(R.string.pc_media_show_session, item.appName),
                    palette = palette,
                    onClick = { onSessionSelected(index) }.takeIf { sessions.size > 1 },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            text =
                if (sessions.size > 1) {
                    pluralStringResource(
                        R.plurals.pc_media_sessions,
                        sessions.size,
                        session.appName,
                        sessions.size,
                    )
                } else {
                    session.appName
                },
            color = palette.muted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
        session.onClose?.let { close -> CloseButton(palette = palette, onClick = close) }
    }
}

/** The small button that ends the session, at the header's end. */
@Composable
private fun CloseButton(palette: PulsePalette, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.padding(start = 6.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (isHovered) palette.track else Color.Transparent)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = onClick,
                ),
    ) {
        Icon(
            icon =
                Icon.Resource(
                    R.drawable.ic_close,
                    ContentDescription.Resource(R.string.accessibility_desc_close),
                ),
            tint = palette.muted,
            modifier = Modifier.size(14.dp),
        )
    }
}

/** A session's dot: a pill in the art's color for the one shown, a small dot for the others. */
@Composable
private fun SessionDot(
    isSelected: Boolean,
    description: String,
    palette: PulsePalette,
    onClick: (() -> Unit)?,
) {
    val width by animateDpAsState(if (isSelected) 18.dp else 6.dp, label = "PulseDot.width")
    val color by
        animateColorAsState(
            if (isSelected) palette.accent else palette.track,
            label = "PulseDot.color",
        )
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.clip(RoundedCornerShape(8.dp))
                .then(
                    if (onClick != null) {
                        Modifier.clickable(role = Role.Button, onClick = onClick).semantics {
                            contentDescription = description
                        }
                    } else {
                        Modifier
                    }
                )
                .padding(vertical = 6.dp),
    ) {
        Box(Modifier.size(width = width, height = 6.dp).background(color, CircleShape))
    }
}

/** The art; a click opens the app. A tinted square with the app's icon when there is no art. */
@Composable
private fun Art(session: PulseSession, palette: PulsePalette, onOpened: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val open = session.onOpen
    Expandable(
        color = Color.Transparent,
        shape = shape,
        onClick =
            open?.let { action ->
                { expandable: Expandable ->
                    action(expandable)
                    onOpened()
                }
            },
        onClickLabel = stringResource(R.string.pc_media_open_app, session.appName),
        defaultMinSize = false,
        modifier = Modifier.size(ArtSize),
    ) { _ ->
        Crossfade(targetState = session.art, label = "PulseArt") { art ->
            val bitmap = remember(art) { (art as? Icon.Loaded)?.asImageBitmap() }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(shape),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.fillMaxSize()
                            .clip(shape)
                            .background(
                                Brush.linearGradient(listOf(palette.accent, palette.secondary))
                            ),
                ) {
                    session.appIcon?.let { icon ->
                        Icon(
                            icon = icon,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(40.dp).clip(CircleShape),
                        )
                    }
                }
            }
        }
    }
}

private val ArtSize = 96.dp

/** Where the media plays (a headset, the speakers); a click opens the output switcher. */
@Composable
private fun OutputPill(session: PulseSession, palette: PulsePalette) {
    val name = session.outputName?.takeIf { it.isNotBlank() } ?: return
    val onClick = session.onOutputClick
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            Modifier.padding(top = 4.dp)
                .clip(CircleShape)
                .background(palette.subtle)
                .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        session.outputIcon?.let { icon ->
            Icon(icon = icon, tint = palette.text, modifier = Modifier.size(14.dp))
        }
        Text(
            text = name.toString(),
            color = palette.text,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A round button of the row. When the session has no such action, the button's usual icon dimmed
 * and disabled, so the row keeps its shape.
 */
@Composable
private fun ActionSlot(
    action: PulseAction?,
    placeholder: Int,
    placeholderLabel: Int,
    palette: PulsePalette,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isEnabled = action != null
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(ButtonSize)
                .clip(CircleShape)
                .background(if (isHovered && isEnabled) palette.track else Color.Transparent)
                .clickable(
                    enabled = isEnabled,
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = { action?.onClick?.invoke() },
                ),
    ) {
        Icon(
            icon =
                action?.icon
                    ?: Icon.Resource(placeholder, ContentDescription.Resource(placeholderLabel)),
            tint = if (isEnabled) palette.text else palette.text.copy(alpha = DISABLED_ALPHA),
            modifier = Modifier.size(20.dp),
        )
    }
}

private const val DISABLED_ALPHA = 0.3f

/** The title, in the theme's heading face (the mock's display font). */
private val TitleStyle
    @Composable
    get() =
        MaterialTheme.typography.titleLarge.copy(
            fontSize = 18.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Bold,
        )

private val ButtonSize = 36.dp
