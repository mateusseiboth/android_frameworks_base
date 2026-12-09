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

package com.android.systemui.desktop.phonehub.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhonelinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.qrcode.QrCodeGenerator
import com.android.systemui.desktop.PcBarColors
import com.android.systemui.desktop.phonehub.PhoneCall
import com.android.systemui.desktop.phonehub.PhoneConversation
import com.android.systemui.desktop.phonehub.PhoneHubContract
import com.android.systemui.desktop.phonehub.PhoneHubState
import com.android.systemui.desktop.phonehub.PhoneNotification
import com.android.systemui.desktop.phonehub.PhonePhoto
import com.android.systemui.desktop.phonehub.PhonePlayer
import com.android.systemui.res.R
import kotlinx.coroutines.delay

/** The bars' colors (PcBarColors) for everything in the panel; `badge` is the accent. */
private val LocalColors = staticCompositionLocalOf { PcBarColors.of(isDarkTheme = false) }

/**
 * The phone panel, in the spirit of ChromeOS's Phone Hub: the phone's name with a battery ring and
 * its signal, a call, what plays (on its own cover), the latest photos, the notifications with an
 * inline reply, and round quick actions. Before a phone is paired it shows the phone app's QR
 * code. Solid surfaces in the bars' colors, light or dark with the system.
 */
@Composable
fun PhoneHubPanel(phoneHub: PhoneHubViewModel, onDismiss: () -> Unit) {
    val state by phoneHub.state.collectAsStateWithLifecycle()
    val isEnabled by phoneHub.isEnabled.collectAsStateWithLifecycle()
    val current = state
    // CapivaConnect was switched off while the panel was open.
    LaunchedEffect(isEnabled) { if (!isEnabled) onDismiss() }
    val colors = PcBarColors.of(androidx.compose.foundation.isSystemInDarkTheme())
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * MAX_SCREEN_FRACTION
    val appear = remember { MutableTransitionState(false).apply { targetState = true } }

    CompositionLocalProvider(LocalColors provides colors) {
        AnimatedVisibility(
            visibleState = appear,
            enter = fadeIn(tween(ENTER_MS)) + scaleIn(tween(ENTER_MS), initialScale = 0.96f, transformOrigin = TransformOrigin.Center),
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = colors.surface,
                contentColor = colors.text,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()).animateContentSize().padding(20.dp),
                ) {
                    PanelContent(phoneHub, current)
                }
            }
        }
    }
}

/** What the panel shows, by the phone's situation. */
@Composable
private fun ColumnScope.PanelContent(phoneHub: PhoneHubViewModel, state: PhoneHubState?) {
    if (state == null) return Connecting()
    if (!state.hasPhone) return InstallPhoneApp(phoneHub)
    Header(phoneHub, state)
    if (!state.isConnected) return Disconnected()
    AnimatedVisibility(visible = state.call != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        state.call?.let { CallCard(phoneHub, it) }
    }
    state.player?.let { MediaCard(phoneHub, it, state.art) }
    if (state.photos.isNotEmpty()) PhotosStrip(phoneHub, state.photos)
    if (state.conversations.isNotEmpty()) MessagesSection(phoneHub, state.conversations)
    if (state.notifications.isNotEmpty()) NotificationsList(phoneHub, state.notifications)
    QuickActions(phoneHub, state)
}

// Header -----------------------------------------------------------------------------------------

@Composable
private fun Header(phoneHub: PhoneHubViewModel, state: PhoneHubState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        BatteryRing(state)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(
                state.name,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PhoneStatusLine(state)
        }
        RoundButton(Icons.Filled.Settings, stringResource(R.string.phone_hub_settings), onClick = phoneHub::onOpenSettings)
    }
}

/** The battery as a ring around the phone, the percentage under the name. Accent while charging. */
@Composable
private fun BatteryRing(state: PhoneHubState) {
    val colors = LocalColors.current
    val isKnown = state.isConnected && state.battery >= 0
    val level by animateFloatAsState(if (isKnown) state.battery / 100f else 0f, tween(RING_MS), label = "battery")
    val ringColor = ringColorOf(state, colors)
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(56.dp)) {
        Canvas(modifier = Modifier.size(56.dp)) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(colors.line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(ringColor, -90f, 360f * level, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(42.dp).clip(CircleShape).background(colors.chip)) {
            Icon(Icons.Filled.Smartphone, contentDescription = null, tint = colors.text, modifier = Modifier.size(22.dp))
        }
    }
}

private fun ringColorOf(state: PhoneHubState, colors: PcBarColors): Color =
    when {
        state.isCharging -> colors.badge
        state.battery in 0..LOW_BATTERY -> DANGER
        else -> colors.text
    }

/** Battery, then the signal bars and the network; or "Not connected". */
@Composable
private fun PhoneStatusLine(state: PhoneHubState) {
    val colors = LocalColors.current
    val style = MaterialTheme.typography.bodyMedium
    if (!state.isConnected) {
        Text(stringResource(R.string.phone_hub_disconnected), color = colors.muted, style = style)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.battery >= 0) {
            if (state.isCharging) Icon(Icons.Filled.Bolt, contentDescription = null, tint = colors.badge, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.phone_hub_battery, state.battery), color = colors.muted, style = style)
        }
        if (state.signal >= 0) {
            Spacer(Modifier.width(4.dp))
            SignalBars(state.signal, colors.muted)
            if (state.network.isNotEmpty()) Text(state.network, color = colors.muted, style = style)
        }
    }
}

/** Four rising bars, [level] of them solid. */
@Composable
private fun SignalBars(level: Int, color: Color) {
    Canvas(modifier = Modifier.size(width = 16.dp, height = 12.dp)) {
        val gap = size.width / 13f
        val barWidth = (size.width - gap * (SIGNAL_BARS - 1)) / SIGNAL_BARS
        (0 until SIGNAL_BARS).forEach { index ->
            val height = size.height * (index + 1) / SIGNAL_BARS
            drawRoundRect(
                color = color.copy(alpha = if (index < level) 1f else 0.28f),
                topLeft = Offset(index * (barWidth + gap), size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
        }
    }
}

@Composable
private fun Disconnected() {
    val colors = LocalColors.current
    Tile {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Filled.PhonelinkOff, contentDescription = null, tint = colors.muted, modifier = Modifier.size(28.dp))
            Text(stringResource(R.string.phone_hub_disconnected_hint), color = colors.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** CapivaConnect did not answer yet: it is starting, or coming back. */
@Composable
private fun Connecting() {
    val colors = LocalColors.current
    Tile {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Filled.Smartphone, contentDescription = null, tint = colors.muted, modifier = Modifier.size(28.dp))
            Text(stringResource(R.string.phone_hub_connecting), color = colors.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// Call -------------------------------------------------------------------------------------------

@Composable
private fun CallCard(phoneHub: PhoneHubViewModel, call: PhoneCall) {
    val colors = LocalColors.current
    val title = if (call.isRinging) R.string.phone_hub_call_ringing else R.string.phone_hub_call_talking
    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.badge.copy(alpha = 0.16f)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Phone, contentDescription = null, tint = colors.badge, modifier = Modifier.size(22.dp))
            Text(
                stringResource(title, call.caller),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            callButtonsOf(call).forEach { button ->
                FilledRoundButton(button.icon, stringResource(button.label), button.color(colors), onClick = { phoneHub.onCallAction(button.action) })
            }
        }
    }
}

private class CallButton(val action: String, val icon: ImageVector, val label: Int, val color: (PcBarColors) -> Color)

private val RINGING_BUTTONS =
    listOf(
        CallButton(PhoneHubViewModel.CALL_MUTE, Icons.Filled.VolumeOff, R.string.phone_hub_silence) { it.chipHover },
        CallButton(PhoneHubViewModel.CALL_REJECT, Icons.Filled.CallEnd, R.string.phone_hub_decline) { DANGER },
        CallButton(PhoneHubViewModel.CALL_ANSWER, Icons.Filled.Phone, R.string.phone_hub_answer) { ANSWER },
    )

private val TALKING_BUTTONS = listOf(CallButton(PhoneHubViewModel.CALL_HANG_UP, Icons.Filled.CallEnd, R.string.phone_hub_hang_up) { DANGER })

private fun callButtonsOf(call: PhoneCall): List<CallButton> = if (call.isRinging) RINGING_BUTTONS else TALKING_BUTTONS

// Media ------------------------------------------------------------------------------------------

/**
 * What plays, on its own cover: the art fills the card, blurred and tinted with its main color, and
 * the controls sit on it in white. Without art the card is the bars' chip color.
 */
@Composable
private fun MediaCard(phoneHub: PhoneHubViewModel, player: PhonePlayer, art: Bitmap?) {
    val colors = LocalColors.current
    val artImage = remember(art) { art?.asImageBitmap() }
    val tint = remember(art) { art?.let(::mainColorOf) }
    val content = if (artImage != null) Color.White else colors.text
    val muted = if (artImage != null) Color.White.copy(alpha = 0.75f) else colors.muted
    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tint ?: colors.chip)) {
        artImage?.let { image ->
            Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(28.dp))
            Box(
                modifier =
                    Modifier.matchParentSize()
                        .background(Brush.verticalGradient(listOf((tint ?: Color.Black).copy(alpha = 0.55f), Color.Black.copy(alpha = 0.6f))))
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Cover(artImage)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                    Text(
                        player.title.ifEmpty { player.name },
                        color = content,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(player.artist.ifEmpty { player.name }, color = muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (player.canSeek) SeekBar(phoneHub, player, content, muted)
            MediaButtons(phoneHub, player, content)
        }
    }
}

/** The color of a 1x1 scale of the cover: its average, dark enough for white text on it. */
private fun mainColorOf(art: Bitmap): Color {
    val pixel = Color(Bitmap.createScaledBitmap(art, 1, 1, true).getPixel(0, 0))
    return Color(red = pixel.red * 0.6f, green = pixel.green * 0.6f, blue = pixel.blue * 0.6f)
}

@Composable
private fun Cover(image: ImageBitmap?) {
    val colors = LocalColors.current
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)).background(colors.chipHover)) {
        if (image == null) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = colors.muted, modifier = Modifier.size(32.dp))
            return@Box
        }
        Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp))
    }
}

@Composable
private fun MediaButtons(phoneHub: PhoneHubViewModel, player: PhonePlayer, content: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth(),
    ) {
        RoundButton(Icons.Filled.SkipPrevious, stringResource(R.string.phone_hub_previous), size = 44.dp, tint = content, isEnabled = player.canGoPrevious, onClick = phoneHub::onPrevious)
        PlayButton(player, content, onClick = phoneHub::onPlayPause)
        RoundButton(Icons.Filled.SkipNext, stringResource(R.string.phone_hub_next), size = 44.dp, tint = content, isEnabled = player.canGoNext, onClick = phoneHub::onNext)
    }
}

/** A large round play or pause, the content color filled. */
@Composable
private fun PlayButton(player: PhonePlayer, content: Color, onClick: () -> Unit) {
    val icon = if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow
    val label = stringResource(if (player.isPlaying) R.string.phone_hub_pause else R.string.phone_hub_play)
    val iconColor = if (content == Color.White) Color.Black else LocalColors.current.surface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(56.dp).clip(CircleShape).background(content).clickable(enabled = player.canPlayPause, onClick = onClick),
    ) {
        Icon(icon, contentDescription = label, tint = iconColor, modifier = Modifier.size(30.dp))
    }
}

/** The position moves on its own while playing; a drag seeks when it ends. */
@Composable
private fun SeekBar(phoneHub: PhoneHubViewModel, player: PhonePlayer, content: Color, muted: Color) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(player) {
        while (player.isPlaying) {
            now = SystemClock.elapsedRealtime()
            delay(TICK_MS)
        }
    }
    var dragged by remember(player) { mutableStateOf<Float?>(null) }
    val length = player.length.coerceAtLeast(1)
    val fraction = (dragged ?: (player.positionAt(now).toFloat() / length)).coerceIn(0f, 1f)
    Column {
        Slider(
            value = fraction,
            onValueChange = { dragged = it },
            onValueChangeFinished = { dragged?.let { phoneHub.onSeek((it * length).toLong()) } },
            colors = SliderDefaults.colors(thumbColor = content, activeTrackColor = content, inactiveTrackColor = content.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth().height(24.dp),
        )
        Row {
            Text(formatTime((fraction * length).toLong()), color = muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(formatTime(player.length), color = muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun formatTime(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000)

// Photos -----------------------------------------------------------------------------------------

@Composable
private fun PhotosStrip(phoneHub: PhoneHubViewModel, photos: List<PhonePhoto>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(R.string.phone_hub_photos))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 4.dp)) {
            items(photos, key = { it.id }) { photo -> PhotoTile(phoneHub, photo) }
        }
    }
}

/** A click opens the photo in this computer's viewer; the button on hover saves it. */
@Composable
private fun PhotoTile(phoneHub: PhoneHubViewModel, photo: PhonePhoto) {
    val colors = LocalColors.current
    val image = remember(photo.thumbnail) { photo.thumbnail?.asImageBitmap() }
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(PHOTO_SIZE)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.chip)
                .hoverable(interactionSource)
                .clickable { phoneHub.onOpenPhoto(photo) },
    ) {
        if (image == null) {
            Icon(Icons.Filled.Image, contentDescription = photo.filename, tint = colors.muted, modifier = Modifier.size(28.dp))
        } else {
            Image(bitmap = image, contentDescription = photo.filename, contentScale = ContentScale.Crop, modifier = Modifier.size(PHOTO_SIZE))
        }
        AnimatedVisibility(visible = isHovered, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
            FilledRoundButton(Icons.Filled.Download, stringResource(R.string.phone_hub_save_photo), colors.surface, size = 30.dp, tint = colors.text, onClick = { phoneHub.onSavePhoto(photo) })
        }
    }
}

// Messages ---------------------------------------------------------------------------------------

@Composable
private fun MessagesSection(phoneHub: PhoneHubViewModel, conversations: List<PhoneConversation>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) { SectionTitle(stringResource(R.string.phone_hub_messages)) }
            PillButton(null, stringResource(R.string.phone_hub_messages_all), onClick = { phoneHub.onOpenMessages() })
        }
        Column(modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(LocalColors.current.chip)) {
            conversations.forEach { conversation -> key(conversation.threadId) { ConversationRow(phoneHub, conversation) } }
        }
    }
}

/** A conversation: who, the last message and when; a click opens it in the messages window. */
@Composable
private fun ConversationRow(phoneHub: PhoneHubViewModel, conversation: PhoneConversation) {
    val colors = LocalColors.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier.fillMaxWidth()
                .background(if (isHovered) colors.chipHover else Color.Transparent)
                .hoverable(interactionSource)
                .clickable { phoneHub.onOpenMessages(conversation.threadId) }
                .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(36.dp).clip(CircleShape).background(colors.chipHover)) {
            Icon(Icons.Filled.Person, contentDescription = null, tint = colors.text, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                conversation.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (conversation.isUnread) FontWeight.Bold else FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(conversation.snippet, color = colors.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(relativeTime(context, conversation.time), color = colors.muted, style = MaterialTheme.typography.labelSmall)
            if (conversation.isUnread) Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(colors.badge))
        }
    }
}

// Notifications ----------------------------------------------------------------------------------

@Composable
private fun NotificationsList(phoneHub: PhoneHubViewModel, notifications: List<PhoneNotification>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.phone_hub_notifications))
        notifications.take(MAX_NOTIFICATIONS).forEach { notification -> key(notification.id) { NotificationCard(phoneHub, notification) } }
    }
}

@Composable
private fun NotificationCard(phoneHub: PhoneHubViewModel, notification: PhoneNotification) {
    val colors = LocalColors.current
    val context = LocalContext.current
    val icon = remember(notification.icon) { notification.icon?.asImageBitmap() }
    var isReplying by remember { mutableStateOf(false) }
    Tile {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(icon)
                Text(
                    listOf(notification.appName, relativeTime(context, notification.time)).filter { it.isNotEmpty() }.joinToString(" · "),
                    color = colors.muted,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (notification.isClearable) {
                    RoundButton(Icons.Filled.Close, stringResource(R.string.phone_hub_dismiss), size = 28.dp, onClick = { phoneHub.onDismissNotification(notification) })
                }
            }
            if (notification.title.isNotEmpty()) {
                Text(notification.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (notification.text.isNotEmpty()) {
                Text(notification.text, color = colors.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            NotificationActions(phoneHub, notification, onReply = { isReplying = !isReplying })
            AnimatedVisibility(visible = isReplying, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                ReplyField(
                    onSend = { text ->
                        phoneHub.onReply(notification, text)
                        isReplying = false
                    }
                )
            }
        }
    }
}

@Composable
private fun AppIcon(icon: ImageBitmap?) {
    val colors = LocalColors.current
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(24.dp).clip(CircleShape).background(colors.chipHover)) {
        icon?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(24.dp)) }
    }
}

private fun relativeTime(context: Context, time: Long): String {
    if (time <= 0) return ""
    return DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
}

@Composable
private fun NotificationActions(phoneHub: PhoneHubViewModel, notification: PhoneNotification, onReply: () -> Unit) {
    val hasReply = notification.replyId != null
    if (!hasReply && notification.actions.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        if (hasReply) PillButton(Icons.AutoMirrored.Filled.Reply, stringResource(R.string.phone_hub_reply), onClick = onReply)
        notification.actions.take(MAX_ACTIONS).forEach { action -> PillButton(null, action, onClick = { phoneHub.onNotificationAction(notification, action) }) }
    }
}

/** The inline reply: Enter or the arrow sends it. */
@Composable
private fun ReplyField(onSend: (String) -> Unit) {
    val colors = LocalColors.current
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val send = { if (text.isNotBlank()) onSend(text.trim()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.phone_hub_reply_hint), color = colors.muted) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            textStyle = MaterialTheme.typography.bodyMedium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            colors =
                TextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface,
                    focusedTextColor = colors.text,
                    unfocusedTextColor = colors.text,
                    cursorColor = colors.badge,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        FilledRoundButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.phone_hub_send), colors.badge, size = 44.dp, tint = colors.badgeText, isEnabled = text.isNotBlank(), onClick = send)
    }
}

// Quick actions ----------------------------------------------------------------------------------

@Composable
private fun QuickActions(phoneHub: PhoneHubViewModel, state: PhoneHubState) {
    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        QuickAction(Icons.Filled.NotificationsActive, stringResource(R.string.phone_hub_ring), onClick = phoneHub::onRing)
        QuickAction(Icons.Filled.UploadFile, stringResource(R.string.phone_hub_send_files), onClick = phoneHub::onSendFiles)
        QuickAction(Icons.Filled.ContentCopy, stringResource(R.string.phone_hub_send_clipboard), onClick = phoneHub::onSendClipboard)
        if (state.link != null) QuickAction(Icons.Filled.Link, stringResource(R.string.phone_hub_open_link), onClick = phoneHub::onOpenLink)
    }
}

/** A round tonal button with its name under it. */
@Composable
private fun RowScope.QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).hoverable(interactionSource).clickable(onClick = onClick).padding(vertical = 6.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(52.dp).clip(CircleShape).background(if (isHovered) colors.chipHover else colors.chip)) {
            Icon(icon, contentDescription = null, tint = colors.text, modifier = Modifier.size(22.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// Empty state ------------------------------------------------------------------------------------

/** Before any phone is paired: the phone app's QR code and what to do. */
@Composable
private fun InstallPhoneApp(phoneHub: PhoneHubViewModel) {
    val colors = LocalColors.current
    val qr = remember { runCatching { QrCodeGenerator.encodeQrCode(PhoneHubContract.PHONE_APP_URL, QR_PIXELS, 1, false).asImageBitmap() }.getOrNull() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).clip(CircleShape).background(colors.chip)) {
            Icon(Icons.Filled.Smartphone, contentDescription = null, tint = colors.text, modifier = Modifier.size(24.dp))
        }
        Text(stringResource(R.string.phone_hub_install_title), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
        qr?.let {
            // White around the code whatever the theme: scanners need the light margin.
            Box(modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).padding(10.dp)) {
                Image(bitmap = it, contentDescription = stringResource(R.string.phone_hub_qr_description), modifier = Modifier.size(176.dp))
            }
        }
        Text(
            stringResource(R.string.phone_hub_install_text),
            color = colors.muted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        PillButton(Icons.Filled.Settings, stringResource(R.string.phone_hub_settings), onClick = phoneHub::onOpenSettings)
    }
}

// Building blocks --------------------------------------------------------------------------------

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = LocalColors.current.muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 4.dp))
}

/** A rounded block in the bars' chip color. */
@Composable
private fun Tile(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalColors.current.chip).padding(14.dp)) { content() }
}

@Composable
private fun RoundButton(
    icon: ImageVector,
    label: String,
    size: Dp = 40.dp,
    tint: Color = LocalColors.current.text,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(size)
                .clip(CircleShape)
                .background(if (isHovered && isEnabled) tint.copy(alpha = 0.12f) else Color.Transparent)
                .hoverable(interactionSource)
                .clickable(enabled = isEnabled, onClick = onClick),
    ) {
        Icon(icon, contentDescription = label, tint = tint.copy(alpha = if (isEnabled) 1f else 0.38f), modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
private fun FilledRoundButton(
    icon: ImageVector,
    label: String,
    color: Color,
    size: Dp = 40.dp,
    tint: Color = Color.White,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(size)
                .clip(CircleShape)
                .background(color.copy(alpha = if (isEnabled) 1f else 0.4f))
                .clickable(enabled = isEnabled, onClick = onClick),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
private fun PillButton(icon: ImageVector?, label: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            Modifier.height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (isHovered) colors.line else colors.surface)
                .hoverable(interactionSource)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val DANGER = Color(0xFFE5484D)
private val ANSWER = Color(0xFF2E9E5B)
private val PHOTO_SIZE = 88.dp
private const val MAX_SCREEN_FRACTION = 0.85f
private const val LOW_BATTERY = 15
private const val SIGNAL_BARS = 4
private const val TICK_MS = 1_000L
private const val ENTER_MS = 160
private const val RING_MS = 600
private const val MAX_NOTIFICATIONS = 6
private const val MAX_ACTIONS = 2
private const val QR_PIXELS = 352
