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

/**
 * Which requests to hide the bars make a desk window fill the screen on its own (#78, #240).
 *
 * A video's fullscreen button does: the app showed its bars while the person used it, then hid
 * them, and once it filled the screen that way it does again at its next request. A game does not:
 * it hides its bars as it starts (or again after a relaunch), so it opens as a normal window with
 * its header. An app of the game category never fills the screen on its own. Either way the
 * Immersive option of the header and F11 still take any window to full screen.
 */
object DesktopImmersiveRequestRule {

    /**
     * How long the top activity must have kept its bars before hiding them: shorter covers the
     * start of a game, which hides them before or right after its first frame, even on a slow PC.
     */
    const val BARS_SHOWN_BEFORE_REQUEST_MS = 10_000L

    /**
     * @param isGame whether the task's app is of the game category.
     * @param barsShownForMs how long the top activity kept its bars before this request.
     * @param hasFilledScreenBefore whether an earlier request of the task filled the screen.
     */
    @JvmStatic
    fun shouldFillScreen(
        isGame: Boolean,
        barsShownForMs: Long,
        hasFilledScreenBefore: Boolean,
    ): Boolean {
        if (isGame) return false
        return hasFilledScreenBefore || barsShownForMs >= BARS_SHOWN_BEFORE_REQUEST_MS
    }
}
