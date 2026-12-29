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

package com.android.systemui.contextualcursor.domain.interactor

import android.content.Context
import android.content.Intent
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.UserHandle
import android.util.Log
import android.view.Display
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.SecureSettings
import javax.inject.Inject

/**
 * PC: opens the pointer actions for a pointer shake or the contextual cursor shortcut (Meta+G), in
 * place of AOSP's temporary call to contextual search (b/484184229).
 *
 * Ordered strategies, the first available one opens, so one gesture never opens two pointers:
 * 1. Google's Magic Pointer, where the Google apps add-on installed it.
 * 2. Smart pointer (packages/apps/PcSmartPointer, microG edition), while the person has it on.
 *
 * Smart pointer gets a broadcast in the person's user rather than a call to contextual search from
 * here: SystemUI runs in the headless system user and the contextual search service opens its app in
 * the caller's user.
 */
@SysUISingleton
class ContextualCursorLauncher
@Inject
constructor(
    @Application private val context: Context,
    private val userTracker: UserTracker,
    private val secureSettings: SecureSettings,
    private val broadcastSender: BroadcastSender,
    private val inputManager: InputManager,
    private val displayManager: DisplayManager,
) {
    private interface Strategy {
        fun isAvailable(userId: Int): Boolean

        fun launch(user: UserHandle, entrypoint: Int, displayId: Int)
    }

    private val strategies: List<Strategy> = listOf(GooglePointer(), SmartPointer())

    /**
     * Opens the first available pointer. [displayId] is where the shortcut was pressed; without it
     * the display holding the cursor is used.
     */
    fun launch(entrypoint: Int, displayId: Int = Display.INVALID_DISPLAY) {
        val user = userTracker.userHandle
        strategies
            .firstOrNull { it.isAvailable(user.identifier) }
            ?.launch(user, entrypoint, displayId)
    }

    private inner class GooglePointer : Strategy {
        private val intent = Intent(ACTION_GOOGLE_POINTER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        override fun isAvailable(userId: Int): Boolean =
            context.packageManager.resolveActivityAsUser(intent, 0, userId) != null

        override fun launch(user: UserHandle, entrypoint: Int, displayId: Int) {
            context.startActivityAsUser(intent, user)
        }
    }

    private inner class SmartPointer : Strategy {
        private val intent = Intent(ACTION_SMART_POINTER).setPackage(SMART_POINTER_PACKAGE)

        override fun isAvailable(userId: Int): Boolean =
            secureSettings.getIntForUser(SETTING_ENABLED, 0, userId) == 1 &&
                context.packageManager.queryBroadcastReceiversAsUser(intent, 0, userId).isNotEmpty()

        override fun launch(user: UserHandle, entrypoint: Int, displayId: Int) {
            val (cursorDisplay, cursor) = findCursor(displayId)
            val trigger =
                Intent(intent)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(EXTRA_ENTRYPOINT, entrypoint)
                    .putExtra(EXTRA_DISPLAY_ID, cursorDisplay)
            cursor?.let {
                trigger.putExtra(EXTRA_X, it.x.toInt()).putExtra(EXTRA_Y, it.y.toInt())
            }
            broadcastSender.sendBroadcastAsUser(trigger, user)
        }
    }

    /** The display and place of the cursor: on [displayId] when given, else wherever it is. */
    private fun findCursor(displayId: Int): Pair<Int, PointF?> {
        val candidates =
            listOf(displayId).filter { it != Display.INVALID_DISPLAY } +
                displayManager.displays.map { it.displayId }
        candidates.forEach { id ->
            readCursor(id)?.let {
                return id to it
            }
        }
        return (candidates.firstOrNull() ?: Display.DEFAULT_DISPLAY) to null
    }

    private fun readCursor(displayId: Int): PointF? =
        try {
            inputManager.getCursorPosition(displayId)
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot read the cursor position", e)
            null
        }

    private companion object {
        const val TAG = "ContextualCursorLauncher"

        /** Google's Magic Pointer (com.google.android.desktop.gpointer.app), its launch action. */
        const val ACTION_GOOGLE_POINTER =
            "com.google.android.desktop.gpointer.app.main.LAUNCH_MAGIC_POINTER"

        /** packages/apps/PcSmartPointer TriggerReceiver and PointerSettings: the names must match. */
        const val SMART_POINTER_PACKAGE = "org.lineageos.pcsmartpointer"
        const val ACTION_SMART_POINTER = "org.lineageos.pcsmartpointer.action.TRIGGER"
        const val EXTRA_X = "org.lineageos.pcsmartpointer.extra.X"
        const val EXTRA_Y = "org.lineageos.pcsmartpointer.extra.Y"
        const val EXTRA_DISPLAY_ID = "org.lineageos.pcsmartpointer.extra.DISPLAY_ID"
        const val EXTRA_ENTRYPOINT = "org.lineageos.pcsmartpointer.extra.ENTRYPOINT"
        const val SETTING_ENABLED = "pc_smart_pointer_enabled"
    }
}
