/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.windowdecor.extension

import android.app.TaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WINDOWING_MODE_PINNED
import android.content.pm.ApplicationInfo
import android.view.WindowInsets
import android.view.WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
import android.view.WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND

val TaskInfo.isTransparentCaptionBarAppearance: Boolean
    get() {
        val appearance = taskDescription?.topOpaqueSystemBarsAppearance ?: 0
        return (appearance and APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND) != 0
    }

val TaskInfo.isLightCaptionBarAppearance: Boolean
    get() {
        val appearance = taskDescription?.topOpaqueSystemBarsAppearance ?: 0
        return (appearance and APPEARANCE_LIGHT_CAPTION_BARS) != 0
    }

/** Whether the task is in fullscreen windowing mode. */
val TaskInfo.isFullscreen: Boolean
    get() = windowingMode == WINDOWING_MODE_FULLSCREEN

/** Whether the task is in pinned windowing mode. */
val TaskInfo.isPinned: Boolean
    get() = windowingMode == WINDOWING_MODE_PINNED

/**
 * PC: whether the desktop window is kept on top of the other windows of its desk (window menu,
 * Win+Shift+T). WM core orders the desk's child tasks by this flag.
 */
val TaskInfo.isAlwaysOnTop: Boolean
    get() = configuration.windowConfiguration.isAlwaysOnTop

/** Whether the task is in multi-window windowing mode. */
val TaskInfo.isMultiWindow: Boolean
    get() = windowingMode == WINDOWING_MODE_MULTI_WINDOW

/** Whether the task is requesting immersive mode. */
val TaskInfo.requestingImmersive: Boolean
    get() {
        // Considered to be requesting immersive when requesting to hide the status bar or the
        // navigation bar (the taskbar of a PC), whichever the app asks for.
        val bars = WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
        return (requestedVisibleTypes and bars) != bars
    }

/** Whether the task's top app is of the game category. */
val TaskInfo.isCategoryGame: Boolean
    get() = topActivityInfo?.applicationInfo?.category == ApplicationInfo.CATEGORY_GAME

/** Whether the task can be resized via dragging the edges of the task. */
fun TaskInfo.isDragResizable(inFullImmersive: Boolean): Boolean =
    if (inFullImmersive) {
        // Task cannot be resized in full immersive.
        false
    } else {
        isFreeform && isVisibleRequested
    }
