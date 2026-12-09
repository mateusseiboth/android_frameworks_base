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

import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import com.android.systemui.CoreStartable
import com.android.systemui.LauncherProxyService
import com.android.systemui.LauncherProxyService.LauncherProxyListener
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.desktop.phonehub.PhoneHubContract as C
import com.android.systemui.desktop.phonehub.PhoneHubRepository
import com.android.systemui.desktop.phonehub.PhoneHubState
import com.android.systemui.desktop.phonehub.PhoneNotification
import com.android.systemui.desktop.phonehub.PhonePhoto
import com.android.systemui.statusbar.policy.KeyguardStateController
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/**
 * The phone panel, opened by the taskbar's CapivaConnect button (Launcher3's PcPhoneButton, through
 * ISystemUiProxy.togglePhoneHub). Every click becomes a command to CapivaConnect, which does the
 * work in the person's user. Main thread only.
 */
@SysUISingleton
class PhoneHubViewModel
@Inject
constructor(
    private val repository: PhoneHubRepository,
    private val popup: PhoneHubPopup,
    private val launcherProxyService: LauncherProxyService,
    private val keyguardStateController: KeyguardStateController,
    private val displayManager: DisplayManager,
) : CoreStartable, LauncherProxyListener {
    /** Null while CapivaConnect is off, or before it answered. */
    val state: StateFlow<PhoneHubState?> = repository.state

    /** CapivaConnect's main switch, for the user on screen. */
    val isEnabled: StateFlow<Boolean> = repository.isEnabled

    override fun start() {
        launcherProxyService.addCallback(this)
    }

    /**
     * The taskbar's button, at [bounds] of the screen [displayId], was clicked. Never over the lock
     * screen: the panel shows the phone's messages.
     */
    override fun onPhoneHubToggled(displayId: Int, bounds: Rect) {
        if (!isEnabled.value || keyguardStateController.isShowing) return
        val display = displayManager.getDisplay(displayId) ?: return
        if (state.value == null) repository.reconnect()
        val isOpened = popup.toggle(PhoneHubAnchor(display, Rect(bounds))) { dismiss -> PhoneHubPanel(phoneHub = this, onDismiss = dismiss) }
        // The newest photos, in case one was taken while the panel was closed.
        if (isOpened) repository.send(C.CMD_REFRESH_PHOTOS)
    }

    fun onPlayPause() = sendMedia(MEDIA_PLAY_PAUSE)

    fun onNext() = sendMedia(MEDIA_NEXT)

    fun onPrevious() = sendMedia(MEDIA_PREVIOUS)

    fun onSeek(positionMs: Long) = repository.send(C.CMD_SEEK, Bundle().apply { putLong(C.KEY_POSITION, positionMs) })

    fun onReply(notification: PhoneNotification, text: String) {
        val replyId = notification.replyId ?: return
        repository.send(
            C.CMD_REPLY,
            Bundle().apply {
                putString(C.KEY_ID, notification.id)
                putString(C.KEY_REPLY_ID, replyId)
                putString(C.KEY_TEXT, text)
            },
        )
    }

    fun onNotificationAction(notification: PhoneNotification, action: String) =
        repository.send(
            C.CMD_NOTIFICATION_ACTION,
            Bundle().apply {
                putString(C.KEY_ID, notification.id)
                putString(C.KEY_ACTION, action)
            },
        )

    fun onDismissNotification(notification: PhoneNotification) = repository.send(C.CMD_DISMISS, idOf(notification.id))

    fun onCallAction(action: String) = repository.send(C.CMD_CALL_ACTION, Bundle().apply { putString(C.KEY_ACTION, action) })

    fun onRing() = repository.send(C.CMD_RING)

    fun onSendClipboard() = repository.send(C.CMD_SEND_CLIPBOARD)

    fun onSavePhoto(photo: PhonePhoto) = repository.send(C.CMD_SAVE_PHOTO, idOf(photo.id))

    // These open a window of CapivaConnect: the panel gets out of its way.
    fun onOpenPhoto(photo: PhonePhoto) = sendAndClose(C.CMD_OPEN_PHOTO, idOf(photo.id))

    fun onSendFiles() = sendAndClose(C.CMD_SEND_FILES)

    fun onOpenLink() = sendAndClose(C.CMD_OPEN_LINK)

    fun onOpenSettings() = sendAndClose(C.CMD_OPEN_SETTINGS)

    /** The messages window, on [threadId]'s conversation when given. */
    fun onOpenMessages(threadId: Long = NO_THREAD) = sendAndClose(C.CMD_OPEN_MESSAGES, Bundle().apply { putLong(C.KEY_THREAD, threadId) })

    private fun sendAndClose(command: String, args: Bundle = Bundle()) {
        popup.dismiss()
        repository.send(command, args)
    }

    private fun sendMedia(action: String) = repository.send(C.CMD_MEDIA, Bundle().apply { putString(C.KEY_ACTION, action) })

    private fun idOf(id: String) = Bundle().apply { putString(C.KEY_ID, id) }

    companion object {
        // MPRIS actions, as KDE Connect sends them.
        private const val MEDIA_PLAY_PAUSE = "PlayPause"
        private const val MEDIA_NEXT = "Next"
        private const val NO_THREAD = -1L
        private const val MEDIA_PREVIOUS = "Previous"

        // The phone app's call actions.
        const val CALL_ANSWER = "answer"
        const val CALL_REJECT = "reject"
        const val CALL_MUTE = "mute"
        const val CALL_HANG_UP = "hangup"
    }
}
