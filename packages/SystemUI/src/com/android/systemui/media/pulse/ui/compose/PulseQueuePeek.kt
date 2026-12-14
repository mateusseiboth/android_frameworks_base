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

import android.media.session.MediaSession
import android.text.format.DateUtils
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.media.pulse.ui.model.PulseQueueItem
import com.android.systemui.media.pulse.ui.viewmodel.PulseQueue
import com.android.systemui.media.pulse.ui.viewmodel.PulseViewModel
import com.android.systemui.res.R

/** [PulseQueue] of the session with [token], followed while the caller is composed. */
@Composable
fun rememberPulseQueue(viewModel: PulseViewModel, token: MediaSession.Token?): PulseQueue {
    val queue = remember(viewModel, token) { viewModel.createQueue(token) }
    LaunchedEffect(queue) { queue.follow() }
    return queue
}

/**
 * The queue peek under the player: the next two items, a click plays one. [isExpanded] shows the
 * rest of the queue when it has more; the handle under the items and the player's queue button
 * switch it. Nothing without a queue.
 */
@Composable
fun PulseQueuePeek(
    queue: PulseQueue,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    accent: Color,
    secondary: Color,
    textColor: Color,
    mutedColor: Color,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    val items = queue.items
    if (items.isEmpty()) return
    val shown = if (isExpanded) items else items.take(PULSE_QUEUE_PEEK_ITEMS)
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
        if (items.size > PULSE_QUEUE_PEEK_ITEMS) {
            val description =
                stringResource(
                    if (isExpanded) R.string.pc_media_queue_less else R.string.pc_media_queue_more
                )
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { onExpandedChange(!isExpanded) }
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
        Text(
            text = item.title.toString(),
            color = textColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (item.durationMs > 0) {
            Text(
                text = DateUtils.formatElapsedTime(item.durationMs / 1000),
                color = mutedColor,
                style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
            )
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

/** How many items of the queue the peek shows before it is expanded. */
const val PULSE_QUEUE_PEEK_ITEMS = 2
