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

package com.android.systemui.screencapture.record.largescreen.ui.compose

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureContent
import com.android.systemui.screencapture.record.largescreen.draw.ui.compose.onShortcut
import com.android.systemui.screencapture.record.largescreen.shared.model.ScreenCaptureRegion
import com.android.systemui.screencapture.record.largescreen.ui.viewmodel.PreCaptureViewModel
import javax.inject.Inject

@ScreenCaptureUiScope
class LargeScreenCaptureContent
@Inject
constructor(private val preCaptureViewModelFactory: PreCaptureViewModel.Factory) :
    ScreenCaptureContent {

    @Composable
    override fun Content() {
        val displayId = LocalContext.current.displayId
        val preCaptureViewModel: PreCaptureViewModel =
            rememberViewModel("PreCaptureViewModel") {
                preCaptureViewModelFactory.create(displayId)
            }

        when {
            preCaptureViewModel.isShowingUi && preCaptureViewModel.recordingIsNotStarted == true ->
                DrawShortcutsBox(preCaptureViewModel) {
                    PreCaptureUI(viewModel = preCaptureViewModel)
                }
            else -> {}
        }
    }
}

/**
 * Takes the keyboard shortcuts of the drawing toolbar before the focused part of the capture screen
 * does. In Selection mode the area selection holds the focus; in Screen mode nothing else asks for
 * it, so this box takes it for the shortcuts to work.
 */
@Composable
private fun DrawShortcutsBox(viewModel: PreCaptureViewModel, content: @Composable () -> Unit) {
    val focusRequester = remember { FocusRequester() }

    val isScreenModeDrawing =
        viewModel.isDrawingAvailable && viewModel.captureRegion == ScreenCaptureRegion.FULLSCREEN

    LaunchedEffect(isScreenModeDrawing) {
        if (isScreenModeDrawing) {
            focusRequester.requestFocus()
        }
    }

    Box(
        modifier =
            Modifier.onPreviewKeyEvent { event ->
                    viewModel.isDrawingAvailable &&
                        viewModel.drawViewModel.onShortcut(event, viewModel::beginCapture)
                }
                .focusRequester(focusRequester)
                .focusable()
    ) {
        content()
    }
}
