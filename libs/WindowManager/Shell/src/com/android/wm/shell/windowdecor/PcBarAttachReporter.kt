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

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.UserHandle
import android.provider.Settings
import android.view.Display
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.desktopmode.isTaskMaximized

/**
 * Tells the PC's floating bar when to sit on the screen's edge (Settings.Secure
 * pc_bar_attach_maximized): while the focused freeform window of a display is maximized, that is
 * its bounds fill the display's stable bounds (DesktopModeUtils.isTaskMaximized, the same test the
 * window's maximize button uses). It writes Settings.System pc_bar_attached, one key per display
 * (SystemUI's PcBarSettings.attachedKey, Launcher3's PcBar.attachedKey), which the taskbar and the
 * status window follow. Main thread only.
 */
class PcBarAttachReporter(
    private val context: Context,
    private val displayController: DisplayController,
) {
    // The task that made each display attached, so only its own changes can end it.
    private val attachedBy = HashMap<Int, Int>()

    // Read once: SystemUI restarts when the option changes.
    private val isEnabled: Boolean =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            ATTACH_SETTING,
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    init {
        // Settings.System outlives this process, a reboot and a user switch: a stored 1 would
        // keep the bar on the edge with no maximized window. Every display starts floating.
        if (isEnabled) {
            context.getSystemService(DisplayManager::class.java).displays.forEach { clear(it.displayId) }
        }
    }

    /** [taskInfo] changed, [isFocused] being whether it is the focused task of its display. */
    fun onTaskChanged(taskInfo: RunningTaskInfo, isFocused: Boolean) {
        if (!isEnabled) return
        val displayId = taskInfo.displayId
        val isMaximized =
            isFocused &&
                taskInfo.windowingMode == WINDOWING_MODE_FREEFORM &&
                displayController.getDisplayLayout(displayId)?.let { isTaskMaximized(taskInfo, it) } == true
        when {
            isMaximized && attachedBy[displayId] == taskInfo.taskId -> Unit
            isMaximized -> report(displayId, taskInfo.taskId)
            isFocused && attachedBy.containsKey(displayId) -> report(displayId, null)
            attachedBy[displayId] == taskInfo.taskId -> report(displayId, null)
        }
    }

    /** [taskInfo] closed, or left the desktop. */
    fun onTaskGone(taskInfo: RunningTaskInfo) {
        if (attachedBy[taskInfo.displayId] == taskInfo.taskId) report(taskInfo.displayId, null)
    }

    private fun clear(displayId: Int) {
        Settings.System.putIntForUser(
            context.contentResolver,
            attachedKey(displayId),
            0,
            UserHandle.USER_CURRENT,
        )
    }

    private fun report(displayId: Int, taskId: Int?) {
        if (taskId == null) attachedBy.remove(displayId) else attachedBy[displayId] = taskId
        Settings.System.putIntForUser(
            context.contentResolver,
            attachedKey(displayId),
            if (taskId == null) 0 else 1,
            UserHandle.USER_CURRENT,
        )
    }

    private fun attachedKey(displayId: Int) =
        if (displayId == Display.DEFAULT_DISPLAY) ATTACHED else "${ATTACHED}_$displayId"

    private companion object {
        const val ATTACH_SETTING = "pc_bar_attach_maximized"
        const val ATTACHED = "pc_bar_attached"
    }
}
