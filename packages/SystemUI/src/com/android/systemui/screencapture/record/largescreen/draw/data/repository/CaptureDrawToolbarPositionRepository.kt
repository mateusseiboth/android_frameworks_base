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

package com.android.systemui.screencapture.record.largescreen.draw.data.repository

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import javax.inject.Inject

/**
 * Remembers where the person dragged the drawing toolbar, for the next openings of the capture
 * screen. The position belongs to one display layout: when the displays change (one added or
 * removed, or a new size), the toolbar goes back to the top. Kept in memory only, like the GNOME
 * extension.
 */
@SysUISingleton
class CaptureDrawToolbarPositionRepository @Inject constructor() {
    private var layoutKey: String? = null
    private var offset: CaptureDrawPoint = CaptureDrawPoint.ORIGIN

    /** The saved offset from the toolbar's home, or none when [key] is a different layout. */
    fun offsetFor(key: String): CaptureDrawPoint =
        offset.takeIf { key == layoutKey } ?: CaptureDrawPoint.ORIGIN

    fun save(key: String, newOffset: CaptureDrawPoint) {
        layoutKey = key
        offset = newOffset
    }
}
