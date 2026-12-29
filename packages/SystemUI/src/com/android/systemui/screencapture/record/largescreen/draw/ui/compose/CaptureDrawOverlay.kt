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

import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.android.systemui.screencapture.record.largescreen.draw.domain.CaptureDrawRenderer
import com.android.systemui.screencapture.record.largescreen.draw.domain.CaptureDrawToolbarHome
import com.android.systemui.screencapture.record.largescreen.draw.shared.model.CaptureDrawPoint
import com.android.systemui.screencapture.record.largescreen.draw.ui.viewmodel.CaptureDrawViewModel
import kotlin.math.roundToInt

// How much shapes outside the selected area fade.
private const val OUTSIDE_SELECTION_FADE = 0.54f

// Below the capture screen's own toolbar, which sits 36dp from the top.
private val TOOLBAR_HOME_TOP = 116.dp

/**
 * The drawing on the capture screen and, with a drawing tool chosen, the layer that takes the
 * pointer. With the Select area tool the pointer goes to the original area selection.
 *
 * @param isAvailable false in Window mode and for screen recording: the drawing hides.
 * @param selectedArea the area being captured in Selection mode, or null for the whole screen.
 */
@Composable
fun CaptureDrawOverlay(
    viewModel: CaptureDrawViewModel,
    isAvailable: Boolean,
    selectedArea: Rect?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier.fillMaxSize().onSizeChanged { size ->
                viewModel.onCanvasSizeChanged(size.width, size.height)
            }
    ) {
        if (isAvailable) {
            DrawingCanvas(viewModel, selectedArea)
        }
        if (isAvailable && viewModel.toolbox.tool.isDrawing) {
            PointerCatcher(viewModel)
        }
    }
}

/** Paints the shapes; outside [selectedArea] they fade, like the screen they will be cut from. */
@Composable
private fun DrawingCanvas(viewModel: CaptureDrawViewModel, selectedArea: Rect?) {
    Canvas(
        modifier =
            Modifier.fillMaxSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }
    ) {
        val shapes = viewModel.board.visibleShapes
        drawIntoCanvas { canvas -> CaptureDrawRenderer.render(canvas.nativeCanvas, shapes) }
        selectedArea?.let { area ->
            clipRect(
                left = area.left.toFloat(),
                top = area.top.toFloat(),
                right = area.right.toFloat(),
                bottom = area.bottom.toFloat(),
                clipOp = ClipOp.Difference,
            ) {
                drawRect(
                    color = Color.Black,
                    alpha = OUTSIDE_SELECTION_FADE,
                    blendMode = BlendMode.DstOut,
                )
            }
        }
    }
}

/** Takes press, drag and release of the primary button (or a touch) and draws with them. */
@Composable
private fun PointerCatcher(viewModel: CaptureDrawViewModel) {
    Box(
        modifier =
            Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Crosshair).pointerInput(viewModel) {
                val unitPx = density
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture

                    down.consume()
                    viewModel.beginStroke(down.position.toDrawPoint(), unitPx)
                    try {
                        var isPressed = true
                        while (isPressed) {
                            val change =
                                awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            isPressed = change?.pressed == true
                            change
                                ?.takeIf { isPressed }
                                ?.let {
                                    viewModel.extendStroke(it.position.toDrawPoint())
                                    it.consume()
                                }
                        }
                    } finally {
                        viewModel.finishStroke()
                    }
                }
            }
    )
}

/**
 * Places the drawing toolbar at the top center, moved by the offset the person dragged it to. The
 * offset is clamped so the whole toolbar stays on the screen.
 */
@Composable
fun CaptureDrawToolbarHost(
    viewModel: CaptureDrawViewModel,
    onCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var hostSize by remember { mutableStateOf(IntSize.Zero) }
    var toolbarSize by remember { mutableStateOf(IntSize.Zero) }
    val homeTopPx = with(LocalDensity.current) { TOOLBAR_HOME_TOP.toPx() }

    Box(modifier = modifier.fillMaxSize().onSizeChanged { hostSize = it }) {
        CaptureDrawToolbar(
            viewModel = viewModel,
            onDrag = { delta ->
                viewModel.dragToolbar(
                    delta = CaptureDrawPoint(delta.x, delta.y),
                    home =
                        CaptureDrawToolbarHome(
                            x = (hostSize.width - toolbarSize.width) / 2f,
                            y = homeTopPx,
                            width = toolbarSize.width.toFloat(),
                            height = toolbarSize.height.toFloat(),
                        ),
                )
            },
            onCapture = onCapture,
            modifier =
                Modifier.align(Alignment.TopCenter)
                    .padding(top = TOOLBAR_HOME_TOP)
                    .offset {
                        IntOffset(
                            viewModel.toolbarOffset.x.roundToInt(),
                            viewModel.toolbarOffset.y.roundToInt(),
                        )
                    }
                    .onSizeChanged { toolbarSize = it },
        )
    }
}

private fun Offset.toDrawPoint(): CaptureDrawPoint = CaptureDrawPoint(x, y)
