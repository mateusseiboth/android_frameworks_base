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

package com.android.systemui.statusbar.quickactions.media.ui.compose

import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.desktop.PcGlassSurface
import com.android.systemui.desktop.pcGlass
import com.android.systemui.desktop.pcGlassColor
import com.android.systemui.desktop.rememberPcGlass
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.pulse.ui.compose.PulsePlayer
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.res.R
import com.android.systemui.shade.ui.ShadeColors
import com.android.systemui.statusbar.quickactions.media.ui.viewmodel.MediaControlPopupViewModel

/**
 * The popup of the bar's media chip: the PC's media player (Pulse) on the panel's surface, frosted
 * like the shade panels with Transparency and blur on. Without the media controls in Compose, the
 * legacy carousel.
 */
@Composable
fun MediaControlPopup(viewModel: MediaControlPopupViewModel, modifier: Modifier = Modifier) {
    if (!MediaControlsInComposeFlag.isEnabled) {
        LegacyMediaControlPopup(viewModel = viewModel, modifier = modifier)
        return
    }
    val context = LocalContext.current
    val pulse =
        rememberViewModel("MediaControlPopup.Pulse") {
            viewModel.pulseViewModelFactory.create(context)
        }
    // Nothing plays any more: the chip goes away and closes the popup. No empty panel meanwhile.
    pulse.selected ?: return
    Box(modifier = modifier.width(PopupWidth).pulsePopupSurface().padding(14.dp)) {
        PulsePlayer(viewModel = pulse, onOpened = viewModel::close)
    }
}

/** The panel behind the player: frosted with Transparency and blur on, else the shade's color. */
@Composable
private fun Modifier.pulsePopupSurface(): Modifier {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val isGlass by rememberPcGlass()
    val shape = RoundedCornerShape(PopupCornerRadius)
    val border = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.08f else 0.06f)
    val surface =
        if (isGlass) {
            pcGlass(pcGlassColor(context, isDark, PcGlassSurface.PANEL), PopupCornerRadius)
        } else {
            val color = ShadeColors.shadePanel(context, blurSupported = false, withScrim = false)
            shadow(8.dp, shape).background(Color(color), shape)
        }
    return surface.border(1.dp, border, shape)
}

private val PopupWidth = 372.dp
private val PopupCornerRadius = 26.dp

@Composable
private fun LegacyMediaControlPopup(
    viewModel: MediaControlPopupViewModel,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier =
            modifier
                .width(400.dp)
                .height(200.dp)
                .clip(
                    shape =
                        RoundedCornerShape(dimensionResource(R.dimen.notification_corner_radius))
                ),
        factory = { _ ->
            viewModel.mediaHost.hostView.apply {
                layoutParams =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
            }
            viewModel.mediaHost.hostView
        },
        onReset = {},
    )
}
