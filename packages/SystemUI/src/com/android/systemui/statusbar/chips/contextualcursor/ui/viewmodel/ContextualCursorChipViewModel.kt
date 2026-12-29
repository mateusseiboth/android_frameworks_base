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

package com.android.systemui.statusbar.chips.contextualcursor.ui.viewmodel

import android.content.Context
import androidx.annotation.StringRes
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.contextualcursor.data.repository.ContextualCursorStatusRepository
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorLauncher
import com.android.systemui.contextualcursor.shared.model.ContextualCursorEntryPoint
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.StatusBarChipLogTags.pad
import com.android.systemui.statusbar.chips.StatusBarChipsLog
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipViewModel
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.google.android.systemui.contextualcursor.aidl.IAppStatus
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * PC: the Magic Pointer chip. Shown while Google's Magic Pointer of the current user reports that
 * it is open (ACTIVE) or holds an unsent draft (WITH_DRAFT), through ContextualCursorService. A
 * click opens it again, as the Googlebook's status bar icon does (entry point STATUS_BAR_ICON).
 * Without the Gemini add-on nothing reports a status and the chip never shows.
 */
@SysUISingleton
class ContextualCursorChipViewModel
@Inject
constructor(
    @Application private val scope: CoroutineScope,
    @Application private val context: Context,
    repository: ContextualCursorStatusRepository,
    selectedUserInteractor: SelectedUserInteractor,
    private val launcher: ContextualCursorLauncher,
    @StatusBarChipsLog private val logger: LogBuffer,
) : OngoingActivityChipViewModel {
    /** How each reported status looks; a status missing here hides the chip. */
    private class ChipLook(@StringRes val text: Int, val colors: ColorsModel)

    private val looks =
        mapOf(
            IAppStatus.ACTIVE to
                ChipLook(R.string.pc_contextual_cursor_chip_active, ColorsModel.AccentThemed),
            IAppStatus.WITH_DRAFT to
                ChipLook(R.string.pc_contextual_cursor_chip_draft, ColorsModel.SystemThemed),
        )

    override val chip: StateFlow<OngoingActivityChipModel> =
        combine(repository.statuses, selectedUserInteractor.selectedUser) { statuses, userId ->
                createChip(statuses[userId] ?: IAppStatus.UNKNOWN)
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), OngoingActivityChipModel.Inactive())

    private fun createChip(status: Int): OngoingActivityChipModel =
        looks[status]?.let(::createActiveChip) ?: OngoingActivityChipModel.Inactive()

    private fun createActiveChip(look: ChipLook): OngoingActivityChipModel.Active =
        OngoingActivityChipModel.Active(
            key = KEY,
            icon =
                OngoingActivityChipModel.ChipIcon.SingleColorIcon(
                    Icon.Resource(
                        R.drawable.ic_pc_contextual_cursor_chip,
                        ContentDescription.Resource(R.string.pc_contextual_cursor_chip_description),
                    )
                ),
            content = OngoingActivityChipModel.Content.Text(context.getString(look.text)),
            colors = look.colors,
            clickBehavior = OngoingActivityChipModel.ClickBehavior.ExpandAction { onChipClicked() },
        )

    private fun onChipClicked() {
        logger.log(TAG, LogLevel.INFO, {}, { "Chip clicked" })
        launcher.launch(ContextualCursorEntryPoint.STATUS_BAR_ICON)
    }

    companion object {
        const val KEY = "ContextualCursor"
        private val TAG = "ContextualCursorVM".pad()
    }
}
