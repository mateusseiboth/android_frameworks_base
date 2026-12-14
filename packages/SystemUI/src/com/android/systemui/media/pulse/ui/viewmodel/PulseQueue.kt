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

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.media.pulse.ui.model.PulseQueueItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The queue of a session while the player is shown: what comes after the item that plays now.
 * Empty when the session exposes no queue (MediaController.getQueue). The controller is made and
 * every call into the session (each a binder call into the app, which may be busy) runs on
 * [backgroundDispatcher]; only the items read are posted to the state.
 */
@Stable
class PulseQueue(
    private val context: Context,
    private val token: MediaSession.Token?,
    private val backgroundDispatcher: CoroutineDispatcher,
) {
    var items by mutableStateOf(emptyList<PulseQueueItem>())
        private set

    /** The item that plays, as last read (on the background thread). */
    @Volatile private var activeId = UNKNOWN_ID

    private val reads = Channel<Unit>(Channel.CONFLATED)
    private val plays = Channel<Long>(Channel.CONFLATED)

    private val callback =
        object : MediaController.Callback() {
            override fun onQueueChanged(queue: List<MediaSession.QueueItem>?) {
                reads.trySend(Unit)
            }

            override fun onMetadataChanged(metadata: MediaMetadata?) {
                reads.trySend(Unit)
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                // Playback states come often (each seek, each buffering): read the queue again
                // only when another item plays.
                if ((state?.activeQueueItemId ?: UNKNOWN_ID) != activeId) reads.trySend(Unit)
            }
        }

    /** Follows the queue until cancelled (the player leaves the screen or the session changes). */
    suspend fun follow() {
        val token = token ?: return
        val controller =
            withContext(backgroundDispatcher) {
                runCatching { MediaController(context, token) }
                    .onFailure { Log.w(TAG, "controller of the session", it) }
                    .getOrNull()
            } ?: return
        try {
            withContext(backgroundDispatcher) {
                controller.registerCallback(callback, Handler(Looper.getMainLooper()))
            }
            coroutineScope {
                launch {
                    for (id in plays) {
                        withContext(backgroundDispatcher) {
                            controller.transportControls.skipToQueueItem(id)
                        }
                    }
                }
                reads.trySend(Unit)
                while (true) {
                    reads.receive()
                    items = withContext(backgroundDispatcher) { readItems(controller) }
                }
            }
        } finally {
            withContext(NonCancellable + backgroundDispatcher) {
                controller.unregisterCallback(callback)
            }
        }
    }

    fun play(item: PulseQueueItem) {
        plays.trySend(item.id)
    }

    /** Background thread: the items after the one that plays. */
    private fun readItems(controller: MediaController): List<PulseQueueItem> {
        val queue =
            runCatching { controller.queue.orEmpty() }
                .onFailure { Log.w(TAG, "queue of ${controller.packageName}", it) }
                .getOrDefault(emptyList())
        activeId = controller.playbackState?.activeQueueItemId ?: UNKNOWN_ID
        val current = queue.indexOfFirst { it.queueId == activeId }
        return queue.drop(current + 1).take(MAX_ITEMS).map { item ->
            PulseQueueItem(
                id = item.queueId,
                title = item.description.title ?: "",
                subtitle = item.description.subtitle,
                art = item.description.iconBitmap?.takeUnless { it.isRecycled },
                durationMs =
                    item.description.extras?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            )
        }
    }

    private companion object {
        const val TAG = "PulseQueue"
        val UNKNOWN_ID = MediaSession.QueueItem.UNKNOWN_ID.toLong()

        /** The most items the expanded queue shows. */
        const val MAX_ITEMS = 8
    }
}
