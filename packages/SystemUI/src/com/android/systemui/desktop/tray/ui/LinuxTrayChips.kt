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

package com.android.systemui.desktop.tray.ui

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.desktop.tray.LinuxTrayItem
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.shared.ui.composable.DesktopStatusBar
import com.android.systemui.statusbar.pipeline.shared.ui.composable.WithAdaptiveTint
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import kotlinx.coroutines.delay

private const val TOOLTIP_DELAY_MS = 500L

/** The tray icons of the Linux apps, left of the status icons; nothing while there are none. */
@Composable
fun LinuxTrayChips(
    tray: LinuxTrayViewModel?,
    areaDark: IsAreaDark,
    modifier: Modifier = Modifier,
) {
    if (tray == null) return
    val items by tray.items.collectAsStateWithLifecycle()
    if (items.isEmpty()) return
    val layout = remember(items) { LinuxTrayLayout.of(items) }

    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = areaDark::isDarkTheme,
    ) { tint ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                modifier
                    .fillMaxHeight()
                    .padding(horizontal = DesktopStatusBar.Dimensions.ElementSpacing / 2)
                    .sysuiResTag("linuxTray"),
        ) {
            if (layout.overflow.isNotEmpty()) {
                OverflowChip(tint = tint, onClick = tray::onOverflowClicked)
            }
            layout.shown.forEach { item ->
                key(item.id) { TrayChip(tray = tray, item = item, tint = tint) }
            }
        }
    }
}

@Composable
private fun TrayChip(tray: LinuxTrayViewModel, item: LinuxTrayItem, tint: Color) {
    BarChip(
        description = item.description,
        tint = tint,
        onClick = { anchor -> tray.onClicked(item, anchor) },
        onSecondaryClick = { anchor -> tray.onSecondaryClicked(item, anchor) },
        onMiddleClick = { tray.onMiddleClicked(item) },
        onScroll = { x, y -> tray.onScrolled(item, x, y) },
    ) {
        LinuxTrayIcon(
            item = item,
            tint = tint,
            size = dimensionResource(R.dimen.status_bar_wifi_signal_size),
        )
    }
}

@Composable
private fun OverflowChip(tint: Color, onClick: (LinuxTrayAnchor) -> Unit) {
    val context = LocalContext.current
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }
    BarChip(
        description = stringResource(R.string.accessibility_linux_tray_overflow),
        tint = tint,
        onClick = onClick,
        onSecondaryClick = onClick,
    ) {
        StatusBarIcon(
            icon =
                Icon.Resource(
                    resId =
                        if (isSingleBar) R.drawable.ic_expand_less_rounded
                        else R.drawable.ic_expand_more_rounded,
                    contentDescription = null,
                ),
            tint = tint,
            iconHeightDp = dimensionResource(R.dimen.status_bar_wifi_signal_size),
        )
    }
}

/**
 * A round button as tall as the bar's other chips; its callbacks get where it is on the screen.
 * Also the bar's sound icon (SoundChip).
 */
@Composable
internal fun BarChip(
    description: String,
    tint: Color,
    onClick: (LinuxTrayAnchor) -> Unit,
    onSecondaryClick: (LinuxTrayAnchor) -> Unit,
    onMiddleClick: () -> Unit = {},
    onScroll: (Float, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var boundsInWindow by remember { mutableStateOf(RectF()) }
    val currentAnchor = { findAnchor(view, boundsInWindow) }
    val tooltip = rememberTooltip(description, isHovered, currentAnchor)
    // A click ends the tooltip: it may open a popup in the same place.
    val withAnchor = { action: (LinuxTrayAnchor) -> Unit ->
        tooltip.hide()
        currentAnchor()?.let(action)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .fillMaxHeight()
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    boundsInWindow = RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
                }
                .linuxTrayPointer(
                    onSecondaryClick = { withAnchor(onSecondaryClick) },
                    onMiddleClick = onMiddleClick,
                    onScroll = onScroll,
                )
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onLongClick = { withAnchor(onSecondaryClick) },
                    onClick = { withAnchor(onClick) },
                )
                .semantics { contentDescription = description }
                .padding(horizontal = 2.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(DesktopStatusBar.Dimensions.ChipHeight)
                    .clip(CircleShape)
                    .background(
                        if (isHovered)
                            tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER)
                        else Color.Transparent
                    ),
            content = content,
        )
    }
}

/** The app's icon in its own colors or, without one, the first letter of its name. */
@Composable
internal fun LinuxTrayIcon(item: LinuxTrayItem, tint: Color, size: Dp) {
    val icon = remember(item.icon) { item.icon?.asImageBitmap() }
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size),
        )
        return
    }
    Text(
        text = item.description.take(1).uppercase(),
        color = tint,
        style = MaterialTheme.typography.labelLargeEmphasized,
    )
}

/**
 * A tooltip with [text] while [isHovered], after a short rest, where [currentAnchor] says. Also for
 * the Bluetooth batteries in the status pill (#357).
 */
@Composable
internal fun rememberTooltip(
    text: String,
    isHovered: Boolean,
    currentAnchor: () -> LinuxTrayAnchor?,
): LinuxTrayTooltip {
    val context = LocalContext.current
    val tooltip = remember(context) { LinuxTrayTooltip(context.applicationContext ?: context) }
    DisposableEffect(tooltip) { onDispose { tooltip.hide() } }
    LaunchedEffect(tooltip, isHovered, text) {
        tooltip.hide()
        if (!isHovered || text.isEmpty()) return@LaunchedEffect
        delay(TOOLTIP_DELAY_MS)
        currentAnchor()?.let { tooltip.show(it, text) }
    }
    return tooltip
}

// The status bar window of the single bar is not at the screen's corner.
internal fun findAnchor(view: View, boundsInWindow: RectF): LinuxTrayAnchor? {
    val display = view.display ?: return null
    val bounds = Rect().also { PcSingleBar.toScreen(view, boundsInWindow).roundOut(it) }
    return LinuxTrayAnchor(display, bounds)
}
