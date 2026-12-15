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

import android.content.ComponentName

/**
 * How SystemUI talks to CapivaConnect's PhoneHubService, by Messenger: one-way messages with
 * Bundles. A copy of CapivaConnect's PhoneHubContract (packages/apps/CapivaConnect): change both
 * together.
 */
internal object PhoneHubContract {
    const val PACKAGE = "org.lineageos.capivaconnect"
    val SERVICE = ComponentName(PACKAGE, "$PACKAGE.hub.PhoneHubService")

    /** The main switch, in the person's secure settings; on by default (unset counts as on). */
    const val SETTING_ENABLED = "capiva_connect_enabled"

    /** Where the phone app is installed from, shown as a QR code while no phone is paired. */
    const val PHONE_APP_URL = "https://play.google.com/store/apps/details?id=br.com.capivapp.connect"

    const val MSG_REGISTER = 1
    const val MSG_UNREGISTER = 2
    const val MSG_COMMAND = 3
    const val MSG_STATE = 100
    const val MSG_ART = 101
    const val MSG_PHOTOS = 102

    const val KEY_HAS_PHONE = "hasPhone"
    const val KEY_NAME = "name"
    const val KEY_CONNECTED = "connected"
    const val KEY_BATTERY = "battery"
    const val KEY_CHARGING = "charging"
    const val KEY_SIGNAL = "signal"
    const val KEY_NETWORK = "network"
    const val KEY_PLAYER = "player"
    const val KEY_PLAYER_NAME = "playerName"
    const val KEY_TITLE = "title"
    const val KEY_ARTIST = "artist"
    const val KEY_IS_PLAYING = "isPlaying"
    const val KEY_POSITION = "position"
    const val KEY_LENGTH = "length"
    const val KEY_UPDATED_AT = "updatedAt"
    const val KEY_CAN_SEEK = "canSeek"
    const val KEY_CAN_NEXT = "canNext"
    const val KEY_CAN_PREVIOUS = "canPrevious"
    const val KEY_CAN_PLAY_PAUSE = "canPlayPause"
    const val KEY_NOTIFICATIONS = "notifications"
    const val KEY_ID = "id"
    const val KEY_APP = "app"
    const val KEY_TEXT = "text"
    const val KEY_TIME = "time"
    const val KEY_ICON = "icon"
    const val KEY_REPLY_ID = "replyId"
    const val KEY_ACTIONS = "actions"
    const val KEY_CLEARABLE = "clearable"
    const val KEY_CALL = "call"
    const val KEY_EVENT = "event"
    const val KEY_CALLER = "caller"
    const val KEY_LINK_URL = "linkUrl"
    const val KEY_LINK_TITLE = "linkTitle"
    const val KEY_CONVERSATIONS = "conversations"
    const val KEY_THREAD = "thread"
    const val KEY_UNREAD = "unread"
    const val KEY_ART = "art"
    const val KEY_PHOTOS = "photos"
    const val KEY_FILENAME = "filename"
    const val KEY_TAKEN_AT = "takenAt"
    const val KEY_THUMBNAIL = "thumbnail"

    const val KEY_COMMAND = "command"
    const val KEY_ACTION = "action"
    const val CMD_MEDIA = "media"
    const val CMD_SEEK = "seek"
    const val CMD_REPLY = "reply"
    const val CMD_NOTIFICATION_ACTION = "notificationAction"
    const val CMD_DISMISS = "dismiss"
    const val CMD_RING = "ring"
    const val CMD_OPEN_PHOTO = "openPhoto"
    const val CMD_SAVE_PHOTO = "savePhoto"
    const val CMD_REFRESH_PHOTOS = "refreshPhotos"
    const val CMD_SEND_FILES = "sendFiles"
    const val CMD_SEND_CLIPBOARD = "sendClipboard"
    const val CMD_OPEN_LINK = "openLink"
    const val CMD_OPEN_SETTINGS = "openSettings"
    const val CMD_CALL_ACTION = "callAction"
    const val CMD_OPEN_MESSAGES = "openMessages"
}
