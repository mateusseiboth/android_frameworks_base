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

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.media.pulse.ui.model.PulseQueueItem
import com.android.systemui.res.R

/**
 * The queue of a session while the player is shown: what comes after the item that plays now.
 * Empty when the session exposes no queue (MediaController.getQueue).
 */
@Stable
class PulseQueue(private val controller: MediaController?) {
    var items by mutableStateOf(emptyList<PulseQueueItem>())
        private set

    private var activeId = MediaSession.QueueItem.UNKNOWN_ID.toLong()

    private val callback =
        object : MediaController.Callback() {
            override fun onQueueChanged(queue: List<MediaSession.QueueItem>?) = refresh()

            override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                // Playback states come often (each seek, each buffering): read the queue again
                // only when another item plays.
                val id = state?.activeQueueItemId ?: MediaSession.QueueItem.UNKNOWN_ID.toLong()
                if (id != activeId) refresh()
            }
        }

    fun start() {
        val controller = controller ?: return
        controller.registerCallback(callback, Handler(Looper.getMainLooper()))
        refresh()
    }

    fun stop() {
        controller?.unregisterCallback(callback)
    }

    fun play(item: PulseQueueItem) {
        controller?.transportControls?.skipToQueueItem(item.id)
    }

    private fun refresh() {
        val controller = controller ?: return
        val queue =
            runCatching { controller.queue.orEmpty() }
                .onFailure { Log.w(TAG, "queue of ${controller.packageName}", it) }
                .getOrDefault(emptyList())
        activeId =
            controller.playbackState?.activeQueueItemId
                ?: MediaSession.QueueItem.UNKNOWN_ID.toLong()
        val current = queue.indexOfFirst { it.queueId == activeId }
        items =
            queue.drop(current + 1).take(MAX_ITEMS).map { item ->
                PulseQueueItem(
                    id = item.queueId,
                    title = item.description.title ?: "",
                    subtitle = item.description.subtitle,
                    art = item.description.iconBitmap?.takeUnless { it.isRecycled },
                )
            }
    }

    private companion object {
        const val TAG = "PulseQueue"
        /** The most items the expanded queue shows. */
        const val MAX_ITEMS = 8
    }
}

/** [PulseQueue] of the session with [token], read while the caller is composed. */
@Composable
fun rememberPulseQueue(token: MediaSession.Token?): PulseQueue {
    val context = LocalContext.current
    val queue = remember(token) { PulseQueue(token?.let { createController(context, it) }) }
    DisposableEffect(queue) {
        queue.start()
        onDispose { queue.stop() }
    }
    return queue
}

private fun createController(context: Context, token: MediaSession.Token): MediaController? =
    runCatching { MediaController(context, token) }.getOrNull()

/**
 * The queue peek under the player: the next two items, a click plays one. A handle shows the rest
 * of the queue when it has more. Nothing without a queue.
 */
@Composable
fun PulseQueuePeek(
    queue: PulseQueue,
    accent: Color,
    secondary: Color,
    textColor: Color,
    mutedColor: Color,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    val items = queue.items
    if (items.isEmpty()) return
    var isExpanded by remember { mutableStateOf(false) }
    val shown = if (isExpanded) items else items.take(PEEK_ITEMS)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth().animateContentSize(),
    ) {
        shown.forEachIndexed { index, item ->
            QueueRow(
                number = index + 1,
                item = item,
                accent = accent,
                secondary = secondary,
                textColor = textColor,
                mutedColor = mutedColor,
                onClick = { queue.play(item) },
            )
        }
        if (items.size > PEEK_ITEMS) {
            val description =
                stringResource(
                    if (isExpanded) R.string.pc_media_queue_less else R.string.pc_media_queue_more
                )
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { isExpanded = !isExpanded }
                        .padding(vertical = 6.dp)
                        .semantics { contentDescription = description },
            ) {
                Box(
                    Modifier.size(width = 32.dp, height = 4.dp)
                        .background(lineColor, RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

@Composable
private fun QueueRow(
    number: Int,
    item: PulseQueueItem,
    accent: Color,
    secondary: Color,
    textColor: Color,
    mutedColor: Color,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = number.toString(),
            color = mutedColor,
            fontSize = 12.sp,
            modifier = Modifier.width(14.dp),
        )
        QueueArt(item = item, accent = accent, secondary = secondary)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title.toString(),
                color = textColor,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                Text(
                    text = subtitle.toString(),
                    color = mutedColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QueueArt(item: PulseQueueItem, accent: Color, secondary: Color) {
    val shape = RoundedCornerShape(9.dp)
    val bitmap = remember(item.art) { item.art?.asImageBitmap() }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(32.dp).clip(shape),
        )
    } else {
        Box(
            Modifier.size(32.dp)
                .clip(shape)
                .background(Brush.linearGradient(listOf(accent, secondary)))
        )
    }
}

private const val PEEK_ITEMS = 2
