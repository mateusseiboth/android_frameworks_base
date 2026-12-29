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

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.WindowInsets
import android.view.WindowManager
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import javax.inject.Inject

/**
 * PC: tells whether a game fills a display, so a pointer shake there (aiming, dragging in a game)
 * does not open the pointer actions. The rule of the Googlebook's SystemUI
 * (ContextualCursorInteractorGoogle): a visible task that is fullscreen, or freeform with the
 * display's stable bounds (the display minus the status and navigation bars), whose app is a game.
 */
@SysUISingleton
class MaximizedGameDetector
@Inject
constructor(
    @Application private val context: Context,
    private val activityTaskManager: ActivityTaskManager,
    private val packageManager: PackageManager,
    private val displayManager: DisplayManager,
) {
    /** Whether a task in each windowing mode fills [stable]; modes missing here never do. */
    private val maximizedByMode: Map<Int, (RunningTaskInfo, Rect) -> Boolean> =
        mapOf(
            WindowConfiguration.WINDOWING_MODE_FULLSCREEN to { _: RunningTaskInfo, _: Rect -> true },
            WindowConfiguration.WINDOWING_MODE_FREEFORM to
                { task: RunningTaskInfo, stable: Rect ->
                    task.configuration.windowConfiguration.bounds == stable
                },
        )

    fun isGameMaximized(displayId: Int): Boolean =
        try {
            val stable = findStableBounds(displayId)
            stable != null &&
                activityTaskManager
                    .getTasks(MAX_TASKS, false, false, displayId)
                    .filter { it.isVisible && it.topActivity != null }
                    .filter { isMaximized(it, stable) }
                    .any { isGame(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Cannot tell whether a game fills display $displayId", e)
            false
        }

    private fun isMaximized(task: RunningTaskInfo, stable: Rect): Boolean =
        maximizedByMode[task.windowingMode]?.invoke(task, stable) == true

    private fun isGame(task: RunningTaskInfo): Boolean {
        val packageName = task.topActivity?.packageName ?: return false
        val info =
            try {
                packageManager.getApplicationInfoAsUser(packageName, 0, task.userId)
            } catch (e: PackageManager.NameNotFoundException) {
                return false
            }
        return info.category == ApplicationInfo.CATEGORY_GAME || (info.flags and FLAG_IS_GAME) != 0
    }

    private fun findStableBounds(displayId: Int): Rect? {
        val display = displayManager.getDisplay(displayId) ?: return null
        val windowManager =
            context.createDisplayContext(display).getSystemService(WindowManager::class.java)
                ?: return null
        val metrics = windowManager.currentWindowMetrics
        val insets =
            metrics.windowInsets.getInsets(
                WindowInsets.Type.navigationBars() or WindowInsets.Type.statusBars()
            )
        return Rect(metrics.bounds).apply {
            inset(insets.left, insets.top, insets.right, insets.bottom)
        }
    }

    private companion object {
        const val TAG = "MaximizedGameDetector"
        const val MAX_TASKS = 50

        /** ApplicationInfo.FLAG_IS_GAME (deprecated, still set by android:isGame). */
        const val FLAG_IS_GAME = 1 shl 25
    }
}
