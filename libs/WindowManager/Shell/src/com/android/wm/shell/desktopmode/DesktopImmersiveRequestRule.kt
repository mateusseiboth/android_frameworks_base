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
package com.android.wm.shell.desktopmode

import android.content.ComponentName

/**
 * A request to hide the bars makes a desk window fill the screen, taskbar included (#78), games
 * too. Games used to be left out (#240: a game filled the screen with no way out). The way out is
 * now always there instead: F11, the Immersive option of the header, and the pointer at the top or
 * bottom edge, which brings back the bars and the header.
 */
object DesktopImmersiveRequestRule {

    /**
     * How long after an activity comes on top its first request to hide the bars still counts as
     * part of its opening: long enough for the first frame of a slow PC.
     */
    const val OPENING_REQUEST_MS = 10_000L

    /**
     * Whether a window keeps its bounds and header when its app asks to hide the bars. An app that
     * asks as it opens (a reader, #486) took the header with it, and with it the close and resize
     * buttons, before the person did anything. Only the first request of the top activity in its
     * first [OPENING_REQUEST_MS] is left out; a later request, as a video's fullscreen button,
     * fills the screen, and so does a game at any time.
     *
     * @param isGame whether the task's app is of the game category.
     * @param isFirstRequest whether this is the first request of the task's top activity.
     * @param onTopForMs how long the top activity has been on top.
     */
    @JvmStatic
    fun shouldKeepWindowAtOpening(
        isGame: Boolean,
        isFirstRequest: Boolean,
        onTopForMs: Long,
    ): Boolean = !isGame && isFirstRequest && onTopForMs < OPENING_REQUEST_MS

    /**
     * Whether a window that filled the screen at its app's request stays that way when the app
     * shows its bars again. A video player shows them with its controls at every touch, key or
     * click, and resizing the window each time blanked the video for seconds (#255). The window
     * comes back when another activity of the app is on top (the player closed), or with F11 and
     * the header.
     *
     * @param filledBy the top activity when the request filled the screen, null if none did.
     * @param topActivity the task's top activity now.
     */
    @JvmStatic
    fun shouldKeepScreenFilled(filledBy: ComponentName?, topActivity: ComponentName?): Boolean =
        filledBy != null && filledBy == topActivity
}
