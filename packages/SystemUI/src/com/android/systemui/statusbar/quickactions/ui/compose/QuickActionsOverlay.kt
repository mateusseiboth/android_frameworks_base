/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.quickactions.ui.compose

import android.graphics.RectF
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.desktop.LocalPcGlassAlpha
import com.android.systemui.desktop.LocalPcGlassClipTop
import com.android.systemui.desktop.PcMediaChipPlacement
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.ui.composable.transitions.PcPanelMotion
import com.android.systemui.scene.ui.composable.Overlay
import com.android.systemui.shade.ui.composable.OverlayScrim
import com.android.systemui.statusbar.quickactions.av.ui.compose.AvControlsChipPopup
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.AvControlsPopupViewModel
import com.android.systemui.statusbar.quickactions.calendar.ui.compose.CalendarPopup
import com.android.systemui.statusbar.quickactions.calendar.ui.viewmodel.CalendarPopupViewModel
import com.android.systemui.statusbar.quickactions.media.ui.compose.MediaControlPopup
import com.android.systemui.statusbar.quickactions.media.ui.viewmodel.MediaControlPopupViewModel
import com.android.systemui.statusbar.quickactions.popups.ui.viewmodel.StatusBarPopupViewModel
import com.android.systemui.statusbar.quickactions.screenrecord.ui.compose.LargeScreenStopRecordingPopup
import com.android.systemui.statusbar.quickactions.screenrecord.ui.viewmodel.LargeScreenStopRecordingPopupViewModel2
import com.android.systemui.statusbar.quickactions.sharescreen.ui.compose.ShareScreenPrivacyIndicatorPopup
import com.android.systemui.statusbar.quickactions.sharescreen.ui.viewmodel.ShareScreenPrivacyIndicatorPopupViewModel
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionOverlayViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation

@SysUISingleton
class QuickActionsOverlay
@Inject
constructor(private val viewModelFactory: QuickActionOverlayViewModel.Factory) : Overlay {

    override val key = Overlays.QuickActions
    override val alwaysCompose: Boolean = false

    override suspend fun activate(): Nothing {
        awaitCancellation()
    }

    @Composable
    override fun ContentScope.Content(modifier: Modifier) {
        val viewModel = rememberViewModel("QuickActionsOverlay") { viewModelFactory.create() }

        // The active panel stays set while the overlay closes, so it goes back into its bar with
        // the overlay's exit motion (#370).
        val activeChip = viewModel.activePanel
        val leavingChip = viewModel.leavingPanel

        // Break early if there's nothing to render
        if (activeChip == null && leavingChip == null) {
            return
        }

        Box(modifier = modifier.fillMaxSize()) {
            OverlayScrim(onClicked = viewModel::close, showBackgroundColor = false)

            // Keyed by panel, so a panel that another chip's panel replaces keeps what it shows
            // while it goes back into its bar.
            for (chip in listOfNotNull(leavingChip, activeChip)) {
                key(chip) {
                    val popupViewModel =
                        rememberViewModel("popupViewModel", key = chip) {
                            chip.panelContentViewModelFactory.create()
                        }
                    val isLeaving = chip != activeChip
                    QuickActionsPanel(
                        popupViewModel,
                        chip.anchorBounds,
                        if (isLeaving) { _ -> } else viewModel::onShadeOverlayBoundsChanged,
                        isLeaving = isLeaving,
                        onLeft = { viewModel.onPanelLeft(chip) },
                    )
                }
            }
        }
    }
}

/**
 * A popup at its chip. The open one is the overlay's [QuickActions.Elements.Panel], which the
 * overlay's transition moves out of the bar and back. One that another chip's popup replaces
 * ([isLeaving]) goes back into its bar by itself with the same motion (PcPanelMotion), then
 * [onLeft] is called.
 */
@Composable
fun ContentScope.QuickActionsPanel(
    viewModel: StatusBarPopupViewModel,
    anchorBounds: RectF?,
    onBoundsChanged: (androidx.compose.ui.geometry.Rect) -> Unit,
    modifier: Modifier = Modifier,
    isLeaving: Boolean = false,
    onLeft: () -> Unit = {},
) {
    val density = LocalDensity.current
    val edgePaddingPx = with(density) { QuickActions.Dimensions.EdgePadding.roundToPx() }
    val placement = rememberPanelPlacement(viewModel)
    val context = LocalContext.current
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }
    // Back into the bar: down into the single bar, up into the top bar.
    val leaveDistancePx =
        with(density) { PcPanelMotion.Distance.toPx() } * if (isSingleBar) 1f else -1f
    val leaveProgress = remember { Animatable(0f) }
    val currentOnLeft by rememberUpdatedState(onLeft)
    LaunchedEffect(isLeaving) {
        if (!isLeaving) {
            leaveProgress.snapTo(0f)
            return@LaunchedEffect
        }
        leaveProgress.animateTo(
            1f,
            tween(
                durationMillis = PcPanelMotion.Duration.inWholeMilliseconds.toInt(),
                easing = PcPanelMotion.Easing,
            ),
        )
        currentOnLeft()
    }

    // How far the popup is out of its bar, 0 to 1: the overlay's transition for the open one, its
    // own motion for one that leaves.
    val state = layoutState
    val content = contentKey
    val shownFraction: () -> Float =
        remember(state, content, isLeaving) {
            if (isLeaving) {
                { 1f - leaveProgress.value }
            } else {
                { state.shownFraction(content) }
            }
        }
    // Two bars: the popup comes down from under the top bar, so the part of it still above where
    // it rests is hidden (as the bar would hide it) instead of sliding over the bar (#346). The
    // single bar's popups rise from the bottom bar and need none.
    val hiddenTopPx: () -> Float =
        remember(isSingleBar, leaveDistancePx, shownFraction) {
            if (isSingleBar) {
                { 0f }
            } else {
                { (1f - shownFraction()) * -leaveDistancePx }
            }
        }

    val panelModifier =
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val popupWidth = placeable.width
                val popupHeight = placeable.height

                var x = 0
                var y = 0

                if (anchorBounds != null) {
                    val desired = placement.place(anchorBounds, popupWidth, popupHeight)
                    val maxRight = constraints.maxWidth - edgePaddingPx
                    x =
                        desired.x.coerceIn(
                            edgePaddingPx,
                            maxOf(edgePaddingPx, maxRight - popupWidth),
                        )
                    val maxBottom = constraints.maxHeight - edgePaddingPx
                    y =
                        desired.y.coerceIn(
                            edgePaddingPx,
                            maxOf(edgePaddingPx, maxBottom - popupHeight),
                        )
                }

                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(x, y)
                }
            }
            .onPlaced { coordinates ->
                val bounds = coordinates.boundsInWindow()
                onBoundsChanged(bounds)
            }
            .then(
                if (isLeaving) {
                    Modifier.graphicsLayer {
                        val progress = leaveProgress.value
                        alpha = 1f - progress
                        translationY = progress * leaveDistancePx
                    }
                } else {
                    Modifier.element(QuickActions.Elements.Panel)
                }
            )
            .drawWithContent {
                val top = hiddenTopPx()
                if (top <= 0f) {
                    drawContent()
                    return@drawWithContent
                }
                // Only the top is cut: the popup's shadow still shows at its sides and bottom.
                clipRect(
                    left = -size.width,
                    top = top,
                    right = size.width * 2,
                    bottom = size.height * 2,
                ) {
                    this@drawWithContent.drawContent()
                }
            }

    val viewRootImpl = LocalView.current.viewRootImpl
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val owner =
        remember(viewRootImpl, lifecycle) {
            object : OnBackPressedDispatcherOwner {
                override val onBackPressedDispatcher =
                    OnBackPressedDispatcher().apply {
                        // viewRootImpl can be null in some preview/test environments
                        viewRootImpl?.let { setOnBackInvokedDispatcher(it.onBackInvokedDispatcher) }
                    }

                override val lifecycle: Lifecycle = lifecycle
            }
        }

    // The frosted popups' blur fades in and out with the popup (the transition's fade), so none is
    // left behind the popup as it closes (#370), and is cut with its hidden top.
    CompositionLocalProvider(
        LocalOnBackPressedDispatcherOwner provides owner,
        LocalPcGlassAlpha provides shownFraction,
        LocalPcGlassClipTop provides hiddenTopPx,
    ) {
        when (viewModel) {
            is MediaControlPopupViewModel -> {
                MediaControlPopup(viewModel = viewModel, modifier = panelModifier)
            }
            is AvControlsPopupViewModel -> {
                AvControlsChipPopup(viewModel = viewModel, modifier = panelModifier)
            }
            is ShareScreenPrivacyIndicatorPopupViewModel -> {
                ShareScreenPrivacyIndicatorPopup(viewModel = viewModel, modifier = panelModifier)
            }
            is LargeScreenStopRecordingPopupViewModel2 -> {
                LargeScreenStopRecordingPopup(viewModel = viewModel, modifier = panelModifier)
            }
            is CalendarPopupViewModel -> {
                CalendarPopup(viewModel = viewModel, modifier = panelModifier)
            }
            else ->
                error(
                    "Unsupported QuickActions ViewModel type: ${viewModel::class.java.simpleName}"
                )
        }
    }
}

/**
 * How far [content] has come in, 0 to 1: its transition's progress towards it, which the popups'
 * fade follows, or 1 when no transition moves it.
 */
private fun SceneTransitionLayoutState.shownFraction(content: ContentKey): Float =
    currentTransitions
        .lastOrNull { it.isTransitioningFromOrTo(content) }
        ?.progressTo(content)
        ?.coerceIn(0f, 1f) ?: 1f

/** Where a popup [width] by [height] goes for the chip at [anchor], before it is kept on screen. */
private fun interface PanelPlacement {
    fun place(anchor: RectF, width: Int, height: Int): IntOffset
}

/**
 * The popups are centered on their chip, below it in the two bars and above the single bar (whose
 * chips report the bar's top as theirs). The media popup has its own place
 * ([mediaPanelPlacement]).
 */
@Composable
private fun rememberPanelPlacement(viewModel: StatusBarPopupViewModel): PanelPlacement {
    val context = LocalContext.current
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }
    if (viewModel is MediaControlPopupViewModel) {
        val displayId = context.displayId
        val gapPx = with(LocalDensity.current) { QuickActions.Dimensions.MediaGap.roundToPx() }
        return remember(isSingleBar, displayId, gapPx) {
            mediaPanelPlacement(isSingleBar, gapPx) { PcMediaChipPlacement.isCentered(displayId) }
        }
    }
    return remember(isSingleBar) { centeredPanelPlacement(isSingleBar) }
}

private fun centeredPanelPlacement(isSingleBar: Boolean) = PanelPlacement { anchor, width, height ->
    IntOffset(
        (anchor.centerX() - width / 2f).roundToInt(),
        (if (isSingleBar) anchor.top - height else anchor.bottom).roundToInt(),
    )
}

/**
 * The media popup. Two bars: right below the chip, starting where the chip starts (the chip sits
 * next to the date, at the left), or centered under it when the top bar really put it in the
 * middle ([isChipCentered]: Center the media player on and room for it there; without room it
 * falls back next to the date). The single bar and its classic layout: above the bar, centered on
 * the chip in the status area. Never at the top right.
 */
private fun mediaPanelPlacement(isSingleBar: Boolean, gapPx: Int, isChipCentered: () -> Boolean) =
    PanelPlacement { anchor, width, height ->
        val isCentered = isSingleBar || isChipCentered()
        val x = if (isCentered) anchor.centerX() - width / 2f else anchor.left
        val y = if (isSingleBar) anchor.top - height - gapPx else anchor.bottom + gapPx
        IntOffset(x.roundToInt(), y.roundToInt())
    }

object QuickActions {
    object Elements {
        val Panel = ElementKey("QuickActionsOverlayPanel")
    }

    object Dimensions {
        val EdgePadding: Dp
            @Composable @ReadOnlyComposable get() = 12.dp

        /** Between the media popup and its bar. */
        val MediaGap: Dp
            @Composable @ReadOnlyComposable get() = 8.dp
    }
}
