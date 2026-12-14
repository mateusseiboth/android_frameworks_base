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

package com.android.systemui.desktop

/**
 * Where the two bars layout really placed the media chip on each display: in the middle of the top
 * bar (Center the media player on, and the middle has room for it), or not. Without room the chip
 * falls back next to the date, and its popup must follow it there. The top bar reports it each
 * time it places the chip; the popup reads it. Main thread only.
 */
object PcMediaChipPlacement {
    private val isCenteredOnDisplay = HashMap<Int, Boolean>()

    @JvmStatic
    fun report(displayId: Int, isCentered: Boolean) {
        isCenteredOnDisplay[displayId] = isCentered
    }

    @JvmStatic fun isCentered(displayId: Int): Boolean = isCenteredOnDisplay[displayId] == true
}
