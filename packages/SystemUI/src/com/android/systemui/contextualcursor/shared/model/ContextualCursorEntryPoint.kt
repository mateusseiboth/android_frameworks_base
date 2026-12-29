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

package com.android.systemui.contextualcursor.shared.model

import android.app.contextualsearch.ContextualSearchManager

/**
 * PC: where the person asked for the pointer actions.
 *
 * The names are the ones Google's Magic Pointer reads from its launch intent (extra_entry_point),
 * so they must not change. [contextualSearchEntrypoint] is what Smart pointer receives.
 * [isRefusedOverGames]: ignored while a game fills the display, as the Googlebook does for the
 * shake (moving the mouse fast is part of playing).
 */
enum class ContextualCursorEntryPoint(
    val contextualSearchEntrypoint: Int,
    val isRefusedOverGames: Boolean = false,
) {
    CURSOR_SHAKE(ContextualSearchManager.ENTRYPOINT_SYSTEM_ACTION, isRefusedOverGames = true),
    KEYBOARD_SHORTCUT(ContextualSearchManager.ENTRYPOINT_KEYBOARD_SHORTCUT),
    STATUS_BAR_ICON(ContextualSearchManager.ENTRYPOINT_SYSTEM_ACTION),
}
