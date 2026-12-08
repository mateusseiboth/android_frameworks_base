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

package com.android.systemui.desktop.phonehub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import com.android.systemui.desktop.phonehub.PhoneHubContract as C

/** What plays on the phone. [position] is the one at [updatedAt] (SystemClock.elapsedRealtime). */
data class PhonePlayer(
    val name: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val position: Long,
    val length: Long,
    val updatedAt: Long,
    val canSeek: Boolean,
    val canGoNext: Boolean,
    val canGoPrevious: Boolean,
    val canPlayPause: Boolean,
) {
    fun positionAt(now: Long = SystemClock.elapsedRealtime()): Long {
        if (!isPlaying) return position
        return (position + now - updatedAt).coerceIn(0, length.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }
}

data class PhoneNotification(
    val id: String,
    val appName: String,
    val title: String,
    val text: String,
    val time: Long,
    val icon: Bitmap?,
    val replyId: String?,
    val actions: List<String>,
    val isClearable: Boolean,
)

/** A call: [event] is ringing or talking. */
data class PhoneCall(val event: String, val caller: String) {
    val isRinging: Boolean
        get() = event == "ringing"
}

data class PhonePhoto(val id: String, val filename: String, val takenAt: Long, val thumbnail: Bitmap?)

data class PhoneLink(val url: String, val title: String)

/** A conversation of the phone's messages; [title] is the other side's numbers. */
data class PhoneConversation(val threadId: Long, val title: String, val snippet: String, val time: Long, val isUnread: Boolean)

/** The phone panel's state; there is none while CapivaConnect is off. */
data class PhoneHubState(
    val hasPhone: Boolean = false,
    val name: String = "",
    val isConnected: Boolean = false,
    /** 0 to 100, -1 when unknown. */
    val battery: Int = -1,
    val isCharging: Boolean = false,
    /** 0 to 4, -1 without a mobile signal. */
    val signal: Int = -1,
    val network: String = "",
    val player: PhonePlayer? = null,
    val art: Bitmap? = null,
    val photos: List<PhonePhoto> = emptyList(),
    val notifications: List<PhoneNotification> = emptyList(),
    val call: PhoneCall? = null,
    val link: PhoneLink? = null,
    val conversations: List<PhoneConversation> = emptyList(),
)

/** Reads the Bundles of [PhoneHubContract]. Pictures are decoded here, off the main thread. */
internal object PhoneHubParser {
    /** The state message: everything but the cover and the photos, which [base] keeps. */
    fun parseState(data: Bundle, base: PhoneHubState): PhoneHubState =
        base.copy(
            hasPhone = data.getBoolean(C.KEY_HAS_PHONE),
            name = data.getString(C.KEY_NAME).orEmpty(),
            isConnected = data.getBoolean(C.KEY_CONNECTED),
            battery = data.getInt(C.KEY_BATTERY, -1),
            isCharging = data.getBoolean(C.KEY_CHARGING),
            signal = data.getInt(C.KEY_SIGNAL, -1),
            network = data.getString(C.KEY_NETWORK).orEmpty(),
            player = data.getBundle(C.KEY_PLAYER)?.let(::parsePlayer),
            notifications = bundles(data, C.KEY_NOTIFICATIONS).map(::parseNotification),
            call = data.getBundle(C.KEY_CALL)?.let { PhoneCall(it.getString(C.KEY_EVENT).orEmpty(), it.getString(C.KEY_CALLER).orEmpty()) },
            link = data.getString(C.KEY_LINK_URL)?.let { PhoneLink(it, data.getString(C.KEY_LINK_TITLE) ?: it) },
            conversations =
                bundles(data, C.KEY_CONVERSATIONS).map {
                    PhoneConversation(
                        threadId = it.getLong(C.KEY_THREAD),
                        title = it.getString(C.KEY_TITLE).orEmpty(),
                        snippet = it.getString(C.KEY_TEXT).orEmpty(),
                        time = it.getLong(C.KEY_TIME),
                        isUnread = it.getBoolean(C.KEY_UNREAD),
                    )
                },
        )

    fun parseArt(data: Bundle): Bitmap? = decode(data.getByteArray(C.KEY_ART))

    fun parsePhotos(data: Bundle): List<PhonePhoto> =
        bundles(data, C.KEY_PHOTOS).map {
            PhonePhoto(
                id = it.getString(C.KEY_ID).orEmpty(),
                filename = it.getString(C.KEY_FILENAME).orEmpty(),
                takenAt = it.getLong(C.KEY_TAKEN_AT),
                thumbnail = decode(it.getByteArray(C.KEY_THUMBNAIL)),
            )
        }

    private fun parsePlayer(data: Bundle): PhonePlayer =
        PhonePlayer(
            name = data.getString(C.KEY_PLAYER_NAME).orEmpty(),
            title = data.getString(C.KEY_TITLE).orEmpty(),
            artist = data.getString(C.KEY_ARTIST).orEmpty(),
            isPlaying = data.getBoolean(C.KEY_IS_PLAYING),
            position = data.getLong(C.KEY_POSITION),
            length = data.getLong(C.KEY_LENGTH),
            updatedAt = data.getLong(C.KEY_UPDATED_AT),
            canSeek = data.getBoolean(C.KEY_CAN_SEEK),
            canGoNext = data.getBoolean(C.KEY_CAN_NEXT),
            canGoPrevious = data.getBoolean(C.KEY_CAN_PREVIOUS),
            canPlayPause = data.getBoolean(C.KEY_CAN_PLAY_PAUSE),
        )

    private fun parseNotification(data: Bundle): PhoneNotification =
        PhoneNotification(
            id = data.getString(C.KEY_ID).orEmpty(),
            appName = data.getString(C.KEY_APP).orEmpty(),
            title = data.getString(C.KEY_TITLE).orEmpty(),
            text = data.getString(C.KEY_TEXT).orEmpty(),
            time = data.getLong(C.KEY_TIME),
            icon = decode(data.getByteArray(C.KEY_ICON)),
            replyId = data.getString(C.KEY_REPLY_ID),
            actions = data.getStringArrayList(C.KEY_ACTIONS).orEmpty(),
            isClearable = data.getBoolean(C.KEY_CLEARABLE),
        )

    private fun bundles(data: Bundle, key: String): List<Bundle> =
        data.getParcelableArrayList(key, Bundle::class.java).orEmpty()

    private fun decode(bytes: ByteArray?): Bitmap? = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
}
