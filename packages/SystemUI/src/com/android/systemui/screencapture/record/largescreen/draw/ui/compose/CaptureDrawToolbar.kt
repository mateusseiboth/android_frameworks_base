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

package com.android.systemui.screencapture.record.largescreen.draw.ui.compose

import android.view.PointerIcon as ViewPointerIcon
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.compose.StyledTooltip
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawStroke
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawSwatch
import com.android.systemui.screencapture.record.largescreen.draw.ui.viewmodel.CaptureDrawViewModel

private val ButtonShape = RoundedCornerShape(12.dp)

// Sized so the whole toolbar, capture button included, fits a 960dp wide screen.
private val ButtonSize = 36.dp
private val SwatchButtonSize = 32.dp
private const val DISABLED_ALPHA = 0.38f

/**
 * The drawing toolbar of the capture screen, after the GNOME Screenshot Draw extension: a drag
 * handle, the tools, fill, colors, thickness, undo and clear.
 */
@Composable
fun CaptureDrawToolbar(
    viewModel: CaptureDrawViewModel,
    onDrag: (Offset) -> Unit,
    onCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.pointerHoverIcon(PointerIcon.Default),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            DragHandle(onDrag = onDrag)
            ToolButtons(viewModel)
            IconToolbarButton(
                label = stringResource(R.string.capture_draw_fill),
                icon = R.drawable.ic_capture_draw_fill,
                isSelected = viewModel.toolbox.isFilled,
                onClick = viewModel.toolbox::toggleFill,
            )
            ToolbarSeparator()
            SwatchButtons(viewModel)
            ToolbarSeparator()
            StrokeButtons(viewModel)
            ToolbarSeparator()
            IconToolbarButton(
                label = stringResource(R.string.capture_draw_undo),
                icon = R.drawable.ic_screenshot_editor_undo,
                isEnabled = viewModel.board.canUndo,
                onClick = viewModel.board::undo,
            )
            IconToolbarButton(
                label = stringResource(R.string.capture_draw_clear),
                icon = R.drawable.ic_capture_draw_clear,
                isEnabled = !viewModel.board.isEmpty,
                onClick = viewModel.board::clear,
            )
            ToolbarSeparator()
            CaptureButton(onCapture = onCapture)
        }
    }
}

/**
 * Takes the shot for the current mode, drawing included. The original capture button sits under
 * the drawing layer while a drawing tool is chosen, so the toolbar carries its own.
 */
@Composable
private fun CaptureButton(onCapture: () -> Unit) {
    val label = "${stringResource(R.string.capture_draw_capture)} (Enter)"
    val colors = MaterialTheme.colorScheme

    StyledTooltip(tooltipText = label) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(ButtonSize)
                    .clip(CircleShape)
                    .background(colors.primary)
                    .clickable(role = Role.Button, onClick = onCapture)
                    .semantics { contentDescription = label },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_capture_draw_shutter),
                contentDescription = null,
                tint = colors.onPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ToolButtons(viewModel: CaptureDrawViewModel) {
    TOOL_ENTRIES.forEach { entry ->
        IconToolbarButton(
            label = "${stringResource(entry.label)} (${entry.keyLabel})",
            icon = entry.icon,
            isSelected = viewModel.toolbox.tool == entry.tool,
            onClick = { viewModel.toolbox.selectTool(entry.tool) },
        )
    }
}

@Composable
private fun SwatchButtons(viewModel: CaptureDrawViewModel) {
    CaptureDrawSwatch.entries.forEach { swatch ->
        ToolbarButton(
            label = stringResource(SWATCH_LABELS.getValue(swatch)),
            isSelected = viewModel.toolbox.swatch == swatch,
            onClick = { viewModel.toolbox.pickSwatch(swatch) },
            size = SwatchButtonSize,
        ) {
            Box(
                modifier =
                    Modifier.size(18.dp)
                        .clip(CircleShape)
                        .background(Color(swatch.color))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            )
        }
    }
}

@Composable
private fun StrokeButtons(viewModel: CaptureDrawViewModel) {
    CaptureDrawStroke.entries.forEach { stroke ->
        val entry = STROKE_ENTRIES.getValue(stroke)
        val isSelected = viewModel.toolbox.stroke == stroke
        ToolbarButton(
            label = stringResource(entry.label),
            isSelected = isSelected,
            onClick = { viewModel.toolbox.pickStroke(stroke) },
        ) {
            Box(
                modifier =
                    Modifier.size(entry.dotSize)
                        .clip(CircleShape)
                        .background(contentColorOf(isSelected = isSelected, isEnabled = true))
            )
        }
    }
}

/** Hold and drag to move the toolbar anywhere on the screen. */
@Composable
private fun DragHandle(onDrag: (Offset) -> Unit) {
    val label = stringResource(R.string.capture_draw_move)
    val context = LocalContext.current
    val grabIcon =
        remember(context) {
            PointerIcon(ViewPointerIcon.getSystemIcon(context, ViewPointerIcon.TYPE_GRAB))
        }
    val currentOnDrag by rememberUpdatedState(onDrag)

    StyledTooltip(tooltipText = label) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(width = 24.dp, height = ButtonSize)
                    .clip(ButtonShape)
                    .pointerHoverIcon(grabIcon)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            currentOnDrag(dragAmount)
                        }
                    }
                    .semantics { contentDescription = label },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_capture_draw_drag),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun IconToolbarButton(
    label: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    isSelected: Boolean = false,
    isEnabled: Boolean = true,
) {
    ToolbarButton(
        label = label,
        isSelected = isSelected,
        isEnabled = isEnabled,
        onClick = onClick,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = contentColorOf(isSelected = isSelected, isEnabled = isEnabled),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ToolbarButton(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    isEnabled: Boolean = true,
    size: Dp = ButtonSize,
    content: @Composable () -> Unit,
) {
    val containerColor =
        MaterialTheme.colorScheme.secondaryContainer.takeIf { isSelected } ?: Color.Transparent

    StyledTooltip(tooltipText = label) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(size)
                    .clip(ButtonShape)
                    .background(containerColor)
                    .clickable(enabled = isEnabled, role = Role.Button, onClick = onClick)
                    .semantics {
                        contentDescription = label
                        selected = isSelected
                    },
        ) {
            content()
        }
    }
}

@Composable
private fun ToolbarSeparator() {
    Box(
        modifier =
            Modifier.padding(horizontal = 4.dp)
                .width(1.dp)
                .height(24.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

@Composable
private fun contentColorOf(isSelected: Boolean, isEnabled: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    return when {
        !isEnabled -> colors.onSurface.copy(alpha = DISABLED_ALPHA)
        isSelected -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
}
