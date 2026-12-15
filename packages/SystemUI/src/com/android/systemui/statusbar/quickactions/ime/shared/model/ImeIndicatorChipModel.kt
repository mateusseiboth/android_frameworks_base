/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.ime.shared.model

import com.android.systemui.inputmethod.data.model.InputMethodModel
import java.util.Locale

/** Model used to display an IME indicator chip in the status bar. */
data class ImeIndicatorChipModel(
    val isVisible: Boolean,
    val selectedSubtype: InputMethodModel.Subtype?,
    /** The selected subtype's language as a short code ("EN", "EN-GB"), see [languageCodeOf]. */
    val languageCode: String? = null,
)

/**
 * The language of [selected] as an upper case code ("EN", "RU"). When another of the [enabled]
 * subtypes has the same language, a hint tells them apart: the country when it differs ("EN-US",
 * "EN-GB"), else the first letters of the layout ("EN-DVO"). Null when [selected] has no language.
 */
fun languageCodeOf(
    selected: InputMethodModel.Subtype,
    enabled: List<InputMethodModel.Subtype>,
): String? {
    val language = selected.language ?: return null
    val code = language.uppercase(Locale.ROOT)
    val sameLanguage =
        enabled.filter {
            !it.isAuxiliary && it.subtypeId != selected.subtypeId && it.language == language
        }
    if (sameLanguage.isEmpty()) return code
    val hint =
        selected.country?.takeIf { country -> sameLanguage.none { it.country == country } }
            ?: selected.layout?.take(LAYOUT_HINT_LENGTH)
            ?: return code
    return "$code-${hint.uppercase(Locale.ROOT)}"
}

private const val LAYOUT_HINT_LENGTH = 3
