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

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.UserHandle
import android.util.Log
import android.view.Display
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.contextualcursor.shared.model.ContextualCursorEntryPoint
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.SecureSettings
import javax.inject.Inject

/**
 * PC: opens the pointer actions for a pointer shake, the contextual cursor shortcut (Meta+G) or the
 * Magic Pointer status bar chip, in place of AOSP's temporary call to contextual search
 * (b/484184229).
 *
 * Ordered strategies, the first available one opens, so one gesture never opens two pointers:
 * 1. Google's Magic Pointer, where the Gemini add-on installed it as a system app.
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
    private val maximizedGameDetector: MaximizedGameDetector,
) {
    private interface Strategy {
        fun isAvailable(userId: Int): Boolean

        fun launch(user: UserHandle, entryPoint: ContextualCursorEntryPoint, displayId: Int)
    }

    private val strategies: List<Strategy> = listOf(GooglePointer(), SmartPointer())

    /**
     * Opens the first available pointer. [displayId] is where the shortcut was pressed; without it
     * the display holding the cursor is used. A shake over a game that fills its display does
     * nothing.
     */
    fun launch(entryPoint: ContextualCursorEntryPoint, displayId: Int = Display.INVALID_DISPLAY) {
        if (entryPoint.isRefusedOverGames && isGameUnderCursor(displayId)) {
            Log.i(TAG, "Ignoring $entryPoint: a game fills the display")
            return
        }
        val user = userTracker.userHandle
        val strategy = strategies.firstOrNull { it.isAvailable(user.identifier) } ?: return
        // PC: which gesture opened it, so a log tells a shake from Meta+G (#606).
        Log.i(TAG, "Opening for $entryPoint on display $displayId")
        strategy.launch(user, entryPoint, displayId)
    }

    /**
     * The launch Google's SystemUI makes (ContextualCursorInteractorGoogle on the Googlebook): the
     * same action, package, extras and flags, on the display of the cursor. Only a system app
     * counts, so an app installed later under the same name never takes the gesture. Its own switch
     * (use_contextual_cursor, on unless Magic Pointer's settings turned it off) is honored, as there.
     */
    private inner class GooglePointer : Strategy {
        private val intent = Intent(ACTION_GOOGLE_POINTER).setPackage(GOOGLE_POINTER_PACKAGE)

        override fun isAvailable(userId: Int): Boolean =
            secureSettings.getIntForUser(SETTING_GOOGLE_POINTER_ENABLED, 1, userId) == 1 &&
                context.packageManager.resolveActivityAsUser(
                    intent,
                    PackageManager.MATCH_SYSTEM_ONLY,
                    userId,
                ) != null

        override fun launch(
            user: UserHandle,
            entryPoint: ContextualCursorEntryPoint,
            displayId: Int,
        ) {
            val (cursorDisplay, cursor) = findCursor(displayId)
            val trigger =
                Intent(intent)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(EXTRA_GOOGLE_ENTRY_POINT, entryPoint.name)
                    .putExtra(EXTRA_GOOGLE_DISPLAY_ID, cursorDisplay)
                    .putExtra(EXTRA_GOOGLE_CURSOR_X, cursor?.x ?: 0f)
                    .putExtra(EXTRA_GOOGLE_CURSOR_Y, cursor?.y ?: 0f)
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(cursorDisplay)
            context.startActivityAsUser(trigger, options.toBundle(), user)
        }
    }

    private inner class SmartPointer : Strategy {
        private val intent = Intent(ACTION_SMART_POINTER).setPackage(SMART_POINTER_PACKAGE)

        override fun isAvailable(userId: Int): Boolean =
            secureSettings.getIntForUser(SETTING_ENABLED, 0, userId) == 1 &&
                context.packageManager.queryBroadcastReceiversAsUser(intent, 0, userId).isNotEmpty()

        override fun launch(
            user: UserHandle,
            entryPoint: ContextualCursorEntryPoint,
            displayId: Int,
        ) {
            val (cursorDisplay, cursor) = findCursor(displayId)
            val trigger =
                Intent(intent)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(EXTRA_ENTRYPOINT, entryPoint.contextualSearchEntrypoint)
                    .putExtra(EXTRA_DISPLAY_ID, cursorDisplay)
            cursor?.let {
                trigger.putExtra(EXTRA_X, it.x.toInt()).putExtra(EXTRA_Y, it.y.toInt())
            }
            broadcastSender.sendBroadcastAsUser(trigger, user)
        }
    }

    private fun isGameUnderCursor(displayId: Int): Boolean =
        maximizedGameDetector.isGameMaximized(findCursor(displayId).first)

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

        /**
         * Google's Magic Pointer: its launch action (activity-alias MainActivityGateway) and the
         * extras its MainActivity reads. The names must match the APK.
         */
        const val GOOGLE_POINTER_PACKAGE = "com.google.android.desktop.gpointer.app"
        const val ACTION_GOOGLE_POINTER =
            "com.google.android.desktop.gpointer.app.main.LAUNCH_MAGIC_POINTER"
        const val EXTRA_GOOGLE_ENTRY_POINT = "extra_entry_point"
        const val EXTRA_GOOGLE_DISPLAY_ID = "extra_display_id"
        const val EXTRA_GOOGLE_CURSOR_X = "extra_cursor_x"
        const val EXTRA_GOOGLE_CURSOR_Y = "extra_cursor_y"
        const val SETTING_GOOGLE_POINTER_ENABLED = "use_contextual_cursor"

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
