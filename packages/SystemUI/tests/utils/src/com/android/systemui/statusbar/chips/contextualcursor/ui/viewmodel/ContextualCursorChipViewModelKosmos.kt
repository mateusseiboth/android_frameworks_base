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

import android.content.applicationContext
import com.android.systemui.contextualcursor.data.repository.ContextualCursorStatusRepository
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorLauncher
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.statusbar.chips.statusBarChipsLogger
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.util.mockito.mock

val Kosmos.contextualCursorStatusRepository: ContextualCursorStatusRepository by
    Kosmos.Fixture { ContextualCursorStatusRepository() }

val Kosmos.contextualCursorChipViewModel: ContextualCursorChipViewModel by
    Kosmos.Fixture {
        ContextualCursorChipViewModel(
            scope = applicationCoroutineScope,
            context = applicationContext,
            repository = contextualCursorStatusRepository,
            selectedUserInteractor = selectedUserInteractor,
            launcher = mock<ContextualCursorLauncher>(),
            logger = statusBarChipsLogger,
        )
    }
