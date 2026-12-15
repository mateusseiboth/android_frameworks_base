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

package com.android.systemui.statusbar.quickactions.shared.model

import android.content.Context
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.quickactions.popups.ui.viewmodel.StatusBarPopupViewModel
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import com.android.systemui.util.time.SystemClock

/**
 * Ids used to track different types of popup chips. Will be used to ensure only one chip is
 * displaying its popup at a time.
 */
sealed class QuickActionChipId(val value: String) {
    data object MediaControl : QuickActionChipId("MediaControl")

    data object AvControlsIndicator : QuickActionChipId("AvControlsIndicator")

    data object ShareScreenPrivacyIndicator : QuickActionChipId("ShareScreenPrivacyIndicator")

    data object AssistantIcon : QuickActionChipId("AssistantIcon")

    data object ImeIndicator : QuickActionChipId("ImeIndicator")

    data object ScreenRecording : QuickActionChipId("ScreenRecording")

    data object Calendar : QuickActionChipId("Calendar")
}

/**
 * Model for an optionally clickable icon that is displayed on the chip.
 *
 * @param isHighlighted shows a highlighted background around this icon
 */
data class ChipIcon(
    val icon: Icon,
    val onClick: (() -> Unit)? = null,
    val isHighlighted: Boolean = false,
    /** False for an icon that keeps its own colors (a full color app icon). */
    val isTinted: Boolean = true,
)

/**
 * The media chip's equalizer: small bars in [accent] (the art's tone, or the theme's when null)
 * that move while [isPlaying] and stand still otherwise.
 */
data class ChipEqualizer(val accent: Color?, val isPlaying: Boolean)

/** Content displayed to the right of the popup chip icons */
sealed class ChipContent {
    data class Text(val text: String) : ChipContent()

    data class IconOnly(val icon: Icon) : ChipContent()

    data class Timer(val chronometer: Chronometer, val timeSource: SystemClock) : ChipContent()
}

/** Model for individual status bar quick action chips. */
sealed class QuickActionChipModel {
    abstract val logName: String
    abstract val chipId: QuickActionChipId

    data class Hidden(override val chipId: QuickActionChipId, val shouldAnimate: Boolean = true) :
        QuickActionChipModel() {
        override val logName = "Hidden(id=$chipId, anim=$shouldAnimate)"
    }

    data class LaunchChip(
        override val chipId: QuickActionChipId,
        val chipContent: ChipContent,
        val onClick: (Context?) -> Unit = {},
        val isSelected: Boolean = false,
        val contentDescription: ContentDescription? = null,
    ) : QuickActionChipModel() {
        override val logName = "Launch(id=$chipId, selected=$isSelected)"
    }

    data class PopupChip(
        override val chipId: QuickActionChipId,
        /** Icons shown on the chip when no specific hover behavior. */
        val icons: List<ChipIcon>,
        val chipContent: ChipContent? = null,
        /** Determines the colors used for the chip. Defaults to system themed colors. */
        val colors: ChipColors = ChipColors.SystemTheme,
        val isPopupShown: Boolean = false,
        val togglePopup: (Context, RectF) -> Unit = { _, _ -> },
        val contentDescription: ContentDescription? = null,
        val popupViewModelFactory: StatusBarPopupViewModel.Factory? = null,
        /** Icons shown in place of [icons] while the pointer is over the chip, if any. */
        val hoverIcons: List<ChipIcon>? = null,
        /**
         * Whether the chip shows a title: larger text and icons, a width kept between a minimum
         * and a maximum, and a title that scrolls while the pointer is over the chip.
         */
        val isTitleChip: Boolean = false,
        /** Buttons after the chip's content. */
        val trailingIcons: List<ChipIcon> = emptyList(),
        /**
         * The media chip: a quiet chip with this equalizer before its title. Its [hoverIcons] are
         * its playback buttons, which slide in after the title while the pointer is over it.
         */
        val equalizer: ChipEqualizer? = null,
    ) : QuickActionChipModel() {
        override val logName = "Shown(id=$chipId, toggled=$isPopupShown)"
    }
}
