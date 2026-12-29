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

package com.android.wm.shell.windowdecor

import android.content.Context
import android.database.ContentObserver
import android.graphics.Rect
import android.hardware.input.InputManager
import android.os.Handler
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.InputEventReceiver
import android.view.InputMonitor
import android.view.MotionEvent
import com.android.internal.policy.SystemBarUtils
import com.android.wm.shell.R

/**
 * Shows the header of a window in full screen (F11, Immersive in the window menu) while the mouse
 * pointer is in the top right corner of its display, so its minimize, restore and close buttons
 * work without leaving full screen (#531). The header hides again when the pointer leaves it.
 * Opt-in with Settings.Secure pc_immersive_corner_buttons (off when unset); off, nothing changes.
 *
 * Only a display whose full screen window hides the bars is watched
 * (DesktopImmersiveController.updateBars, so the taskbar stays hidden while the header shows),
 * with a gesture monitor that reads the pointer and lets every event through. Main thread only
 * ([mainHandler]'s).
 */
class ImmersiveCornerReveal(
    private val context: Context,
    private val mainHandler: Handler,
    private val findDecoration: (taskId: Int) -> WindowDecorationWrapper?,
) {
    private val inputManager = context.getSystemService(InputManager::class.java)

    /** The task of each display whose full screen window hides the bars. */
    private val fullScreenTasks = HashMap<Int, Int>()

    /** The pointer watch of each display, while its full screen window can show its header. */
    private val monitors = HashMap<Int, CornerMonitor>()

    private var isEnabled = readEnabled()

    init {
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(SETTING),
            false,
            object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) = onSettingChanged()
            },
            UserHandle.USER_ALL,
        )
    }

    private fun readEnabled(): Boolean =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            SETTING,
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    private fun onSettingChanged() {
        isEnabled = readEnabled()
        (fullScreenTasks.keys + monitors.keys).forEach(::update)
    }

    /** [taskId]'s full screen window hides the bars of [displayId] now, or none does (null). */
    fun onFullScreenTaskChanged(displayId: Int, taskId: Int?) {
        if (fullScreenTasks[displayId] == taskId) return
        if (taskId == null) {
            fullScreenTasks.remove(displayId)
        } else {
            fullScreenTasks[displayId] = taskId
        }
        // Read again: the observer misses the switch to a user who set it otherwise.
        isEnabled = readEnabled()
        update(displayId)
    }

    /** Watches the pointer on [displayId] for its full screen window, or stops. */
    private fun update(displayId: Int) {
        val taskId = if (isEnabled) fullScreenTasks[displayId] else null
        val monitor = monitors[displayId]
        if (monitor?.taskId == taskId) return
        if (monitor != null) {
            monitors.remove(displayId)
            monitor.dispose()
        }
        if (taskId == null) return
        monitors[displayId] = CornerMonitor(displayId, taskId)
    }

    override fun toString(): String =
        "ImmersiveCornerReveal{enabled=$isEnabled fullScreenTasks=$fullScreenTasks " +
            "watchedDisplays=${monitors.keys}}"

    private inner class CornerMonitor(displayId: Int, val taskId: Int) {
        private val inputMonitor: InputMonitor =
            inputManager.monitorGestureInput(MONITOR_NAME, displayId)
        private val receiver =
            object : InputEventReceiver(inputMonitor.inputChannel, mainHandler.looper) {
                override fun onInputEvent(event: InputEvent) {
                    if (event is MotionEvent) onMotionEvent(event)
                    finishInputEvent(event, false)
                }
            }
        private val cornerWidth =
            context.resources.getDimensionPixelSize(R.dimen.desktop_immersive_corner_reveal_width)
        private val headerHeight = SystemBarUtils.getDesktopViewAppHeaderHeightPx(context)
        private var isRevealed = false

        // Each kind of event this watch skips is logged once, so a log tells where the reveal
        // stopped without a line per pointer move (#531).
        private val loggedSkips = HashSet<String>()

        init {
            Log.i(TAG, "watching display $displayId for task $taskId, corner ${cornerWidth}px, " +
                "header ${headerHeight}px")
        }

        private fun logSkipOnce(reason: String) {
            if (loggedSkips.add(reason)) Log.i(TAG, "task $taskId: skipped $reason")
        }

        /**
         * The pointer in the top right corner shows the header, and keeps it while on the header.
         * A hover exit comes before each press of a button, so only positions count.
         */
        private fun onMotionEvent(event: MotionEvent) {
            if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                logSkipOnce("source 0x${Integer.toHexString(event.source)}")
                return
            }
            if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) return
            val decoration = findDecoration(taskId)
            if (decoration == null) {
                logSkipOnce("event with no window decoration")
                return
            }
            val bounds = decoration.taskInfo.configuration.windowConfiguration.bounds
            val left = if (isRevealed) bounds.left else bounds.right - cornerWidth
            // A status bar revealed at the top edge pushes the header down under it.
            val revealedHeight = maxOf(headerHeight, decoration.laidOutCaptionHeight)
            val height = if (isRevealed) revealedHeight else headerHeight
            val zone = Rect(left, bounds.top, bounds.right, bounds.top + height)
            val isInZone = zone.contains(event.x.toInt(), event.y.toInt())
            if (isInZone != isRevealed) {
                Log.i(TAG, "task $taskId: header ${if (isInZone) "shown" else "hidden"} at " +
                    "(${event.x.toInt()}, ${event.y.toInt()}) action ${event.actionMasked}, " +
                    "zone $zone, bounds $bounds")
            }
            isRevealed = isInZone
            decoration.setRevealedByPointer(isRevealed)
        }

        fun dispose() {
            Log.i(TAG, "stopped watching task $taskId")
            findDecoration(taskId)?.clearRevealedByPointer()
            receiver.dispose()
            inputMonitor.dispose()
        }
    }

    private companion object {
        const val SETTING = "pc_immersive_corner_buttons"
        const val MONITOR_NAME = "immersive-corner-reveal"
        const val TAG = "ImmersiveCornerReveal"
    }
}
