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

package com.android.systemui.desktop.phonehub.ui

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.res.R

/**
 * The phone in the status pill: a phone and, while it is connected, its battery. A click opens the
 * phone panel. Nothing while CapivaConnect is off; faded while the paired phone is out of reach.
 */
@Composable
fun PhoneHubChip(
    phoneHub: PhoneHubViewModel?,
    tint: Color,
    hoverColor: Color,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    if (phoneHub == null) return
    val state by phoneHub.state.collectAsStateWithLifecycle()
    val current = state ?: return
    val view = LocalView.current
    var boundsInWindow by remember { mutableStateOf(RectF()) }
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val description = stringResource(R.string.accessibility_phone_hub)
    val isFaded = current.hasPhone && !current.isConnected

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier =
            modifier
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(if (isHovered) hoverColor else Color.Transparent)
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    boundsInWindow = RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
                }
                .hoverable(interactionSource)
                .clickable(interactionSource = interactionSource, indication = null) {
                    findAnchor(view, boundsInWindow)?.let(phoneHub::onChipClicked)
                }
                .semantics { contentDescription = description }
                .sysuiResTag("phoneHub")
                .padding(horizontal = 6.dp)
                .alpha(if (isFaded) FADED_ALPHA else 1f),
    ) {
        Icon(Icons.Filled.Smartphone, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        if (current.isConnected && current.battery >= 0) {
            Text(
                text = stringResource(R.string.phone_hub_battery, current.battery),
                color = tint,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
        }
    }
}

private const val FADED_ALPHA = 0.55f

// The status bar window of the single bar is not at the screen's corner.
private fun findAnchor(view: View, boundsInWindow: RectF): PhoneHubAnchor? {
    val display = view.display ?: return null
    val bounds = Rect().also { PcSingleBar.toScreen(view, boundsInWindow).roundOut(it) }
    return PhoneHubAnchor(display, bounds)
}
