/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.shade.ui.composable

import android.annotation.SuppressLint
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.LowestZIndexContentPicker
import com.android.compose.modifiers.thenIf
import com.android.mechanics.behavior.VerticalExpandContainerSpec
import com.android.mechanics.behavior.verticalExpandContainerBackground
import com.android.mechanics.compose.modifier.motionDriver
import com.android.systemui.desktop.PcBarSettings
import com.android.systemui.desktop.PcGlassSurface
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.desktop.pcGlass
import com.android.systemui.desktop.pcGlassColor
import com.android.systemui.qs.ui.composable.TileRevealFlag
import com.android.systemui.res.R
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.ui.composable.LocalSceneContainerPreloadedResources
import com.android.systemui.shade.ui.ShadeColors.shadePanel
import com.android.systemui.shade.ui.ShadeColors.shadePanelScrimBehind
import com.android.systemui.shade.ui.composable.OverlayShade.Colors
import com.android.systemui.shade.ui.composable.OverlayShade.Dimensions
import com.android.systemui.shade.ui.composable.OverlayShade.rememberShadeExpansionMotion
import kotlin.math.min

/** Renders a lightweight shade UI container, as an overlay. */
@Composable
fun ContentScope.OverlayShade(
    panelElement: ElementKey,
    alignmentOnWideScreens: Alignment.Horizontal,
    statusBarHeightPx: Int,
    enableTransparency: Boolean,
    onScrimClicked: () -> Unit,
    modifier: Modifier = Modifier,
    isNotificationsPanel: Boolean = false,
    onBackgroundPlaced: (bounds: Rect, topCornerRadius: Float, bottomCornerRadius: Float) -> Unit =
        { _, _, _ ->
        },
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val isFullWidth = LocalSceneContainerPreloadedResources.current.isFullWidthShade
    val panelSpec = rememberShadeExpansionMotion(isFullWidth)
    val panelCornerRadiusPx = with(LocalDensity.current) { panelSpec.radius.toPx() }
    // The single bar of a PC is at the bottom of the screen: each panel opens above its button, as
    // the bar's other popups do (#346), and kept on the screen. Before the button was laid out, at
    // the bar's right end.
    val context = LocalContext.current
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }
    val isPc = remember(context) { PcSingleBar.isPc(context) }
    // With the separate panels (pc_separate_shade) each button opens its own panel, one at a time.
    val isSeparate = remember(context) { PcBarSettings.isSeparateShade(context) }
    val anchorStartPadding =
        if (isSingleBar && !isFullWidth) {
            rememberAnchorStartPadding(
                PcSingleBar.findPanelAnchorPx(isNotificationsPanel, isSeparate)
            )
        } else {
            null
        }
    val isAtAnchor = anchorStartPadding != null
    val panelAlignment =
        when {
            isSingleBar && isFullWidth -> Alignment.BottomCenter
            // Screen pixels: the start padding is from the left edge, whatever the layout direction.
            isAtAnchor -> AbsoluteAlignment.BottomLeft
            isSingleBar -> Alignment.BottomEnd
            isFullWidth -> Alignment.TopCenter
            alignmentOnWideScreens == Alignment.End -> Alignment.TopEnd
            else -> Alignment.TopStart
        }
    val panelAlignmentOnWideScreens =
        when {
            isAtAnchor -> Alignment.CenterHorizontally
            isSingleBar -> Alignment.End
            else -> alignmentOnWideScreens
        }
    val panelStatusBarHeightPx = if (isSingleBar) 0 else statusBarHeightPx
    // The single bar's room at the screen's bottom: its height and the gap it floats above the
    // edge. The taskbar reports no navigation bar inset while it is transient (gesture navigation)
    // or auto hides, and the panels then opened at the screen's bottom, behind the bar (#606). The
    // room stays as the heads-up cards keep it (DesktopHeadsUpCardsWindow.findBarClearance).
    val singleBarClearancePx =
        if (isSingleBar && !isFullWidth) {
            remember(context) {
                val density = context.resources.displayMetrics.density
                PcBarSettings.barHeightPx(context) +
                    Math.round(PcBarSettings.bottomGapDp(context) * density)
            }
        } else {
            0
        }
    // The single bar has one button for the quick settings and the notifications: they open as one
    // column above the status icons, the notifications above the quick settings. The quick settings
    // panel tells how tall it is, and the notifications panel stands on top of it.
    // With the separate panels nothing stacks.
    val isStackedOnQuickSettings =
        isSingleBar && !isFullWidth && isNotificationsPanel && !isSeparate
    val quickSettingsHeightPx = if (isStackedOnQuickSettings) PcSingleBar.quickSettingsPanelHeightPx else 0f
    val stackedBottomPadding =
        with(LocalDensity.current) {
            if (quickSettingsHeightPx > 0f) quickSettingsHeightPx.toDp() + Dimensions.PanelPaddingHorizontal
            else 0.dp
        }
    if (isSingleBar && !isFullWidth && !isNotificationsPanel) {
        DisposableEffect(Unit) { onDispose { PcSingleBar.quickSettingsPanelHeightPx = 0f } }
    }

    // The notifications stand on the quick settings in an overlay drawn below this one: this
    // overlay's scrim, over the whole screen, took every click on them and closed both (#253).
    // The notifications' own scrim closes the pair on a click beside the panels.
    val isUnderNotifications =
        isSingleBar &&
            !isFullWidth &&
            !isNotificationsPanel &&
            Overlays.NotificationsShade in layoutState.currentOverlays

    Box(modifier) {
        // A PC's panels float over the desktop: no veil over the whole screen, only the screen
        // behind each panel is blurred (#248).
        if (!isUnderNotifications) {
            OverlayScrim(
                showBackgroundColor = enableTransparency && !isPc,
                onClicked = onScrimClicked,
            )
        }

        Box(
            modifier =
                Modifier.fillMaxSize()
                    .panelContainerPadding(
                        isFullWidth,
                        panelAlignmentOnWideScreens,
                        panelStatusBarHeightPx,
                        singleBarClearancePx,
                    )
                    .absolutePadding(left = anchorStartPadding ?: 0.dp)
                    // With no status bar above it, a tall single bar panel reached the screen's top
                    // edge: its corners went off the screen and a long list looked cut (#410). It
                    // keeps the same gap from the top as from the screen's side, and scrolls inside.
                    .padding(
                        top =
                            when {
                                isSingleBar && !isFullWidth -> Dimensions.PanelPaddingHorizontal
                                // Below a PC's top status bar, the same small gap as above the
                                // single bar (#475).
                                isPc && !isFullWidth -> Dimensions.PanelBarGap
                                else -> 0.dp
                            }
                    )
                    // The panels opened touching the single bar's edge (#475): a small gap between
                    // the bar and the panel, the stacked notifications going up with it.
                    .padding(bottom = if (isSingleBar && !isFullWidth) Dimensions.PanelBarGap else 0.dp)
                    .padding(bottom = stackedBottomPadding),
            contentAlignment = panelAlignment,
        ) {
            Panel(
                enableTransparency = enableTransparency,
                isPc = isPc,
                spec = panelSpec,
                modifier =
                    Modifier.overscroll(verticalOverscrollEffect)
                        .element(panelElement)
                        .thenIf(TileRevealFlag.isEnabled) {
                            Modifier.motionDriver(
                                contentScope = this@OverlayShade,
                                label = "OverlayShade",
                            )
                        }
                        .width(Dimensions.PanelWidth)
                        // TODO(440566878): Investigate if this can be optimized by replacing with
                        // onLayoutRectChanged.
                        .onPlaced { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            val isTopRounded = panelSpec.isFloating
                            val bottomCornerRadius: Float =
                                if (isTopRounded) {
                                    min(panelCornerRadiusPx, bounds.height / 2)
                                } else {
                                    min(panelCornerRadiusPx, bounds.height)
                                }
                            val topCornerRadius = if (isTopRounded) bottomCornerRadius else 0f
                            if (isSingleBar && !isNotificationsPanel) {
                                PcSingleBar.quickSettingsPanelHeightPx = bounds.height
                            }
                            onBackgroundPlaced(bounds, topCornerRadius, bottomCornerRadius)
                        },
                header = header.takeIf { isFullWidth },
                content = {
                    Box(
                        Modifier
                            // Prevent this element from resizing during the container reveal
                            // animation. The parent clips the content, so remeasuring the
                            // children (especially text) on every frame is unnecessary and
                            // can cause performance issues (jank).
                            .approachLayout(
                                isMeasurementApproachInProgress = { layoutState.isTransitioning() }
                            ) { measurable, constraints ->
                                if (layoutState.currentTransition == null) {
                                    return@approachLayout measurable.measure(constraints).run {
                                        layout(width, height) { place(0, 0) }
                                    }
                                }

                                // Make sure that this layout node has the same size than when we
                                // are at rest.
                                val widthAtRest = lookaheadSize.width
                                val fixedWidthConstraints =
                                    constraints.copy(minWidth = widthAtRest, maxWidth = widthAtRest)
                                measurable.measure(fixedWidthConstraints).run {
                                    layout(width, height) { place(IntOffset.Zero) }
                                }
                            }
                    ) {
                        content()
                    }
                },
            )
        }

        if (!isFullWidth) {
            header()
        }
    }
}

@Composable
private fun ContentScope.Panel(
    enableTransparency: Boolean,
    isPc: Boolean,
    spec: VerticalExpandContainerSpec,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    // A PC's frosted panel: the bars' tone, a little denser for its text, with only the screen
    // behind the panel blurred (a blur region of the window, which leaves the panel's contents
    // interactive).
    val isPcGlass = isPc && enableTransparency
    val background =
        if (isPcGlass) {
            pcGlassColor(LocalContext.current, isSystemInDarkTheme(), PcGlassSurface.PANEL)
        } else {
            Colors.panelBackground(enableTransparency)
        }
    val glass = if (isPcGlass) Modifier.pcGlass(Color.Transparent, spec.radius) else Modifier
    Box(
        modifier =
            modifier
                .disableSwipesWhenScrolling()
                .then(glass)
                .verticalExpandContainerBackground(background, spec)
    ) {
        Column {
            header?.invoke()
            content()
        }
    }
}

/**
 * The room left of a panel centered over its button at [anchorPx] on the screen
 * ([PcSingleBar.findPanelStartPx]), past the panel's padding from the screen's edge, or null while the
 * button was not laid out. The single bar's notification stack is placed with the same numbers.
 */
@Composable
private fun rememberAnchorStartPadding(anchorPx: Float): Dp? {
    val density = LocalDensity.current
    // The width the stack reads too, again when the screen changes.
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val screenWidthPx = remember(context, configuration) { context.resources.displayMetrics.widthPixels }
    val panelWidthPx = with(density) { Dimensions.PanelWidth.roundToPx() }
    val paddingPx = with(density) { Dimensions.PanelPaddingHorizontal.roundToPx() }
    val startPx =
        PcSingleBar.findPanelStartPx(anchorPx, screenWidthPx, panelWidthPx, paddingPx) ?: return null
    return with(density) { (startPx - paddingPx).toDp() }
}

@Composable
@ReadOnlyComposable
@SuppressLint("ConfigurationScreenWidthHeight")
private fun getHalfScreenWidth() = LocalConfiguration.current.screenWidthDp.dp / 2

@Composable
private fun Modifier.panelContainerPadding(
    isFullWidthPanel: Boolean,
    alignment: Alignment.Horizontal,
    statusBarHeightPx: Int,
    bottomBarHeightPx: Int = 0,
): Modifier {
    if (isFullWidthPanel) {
        return this
    }
    // On wide screens, the shade panel width is limited to half the screen width.
    val halfScreenWidth = getHalfScreenWidth()
    val (startPadding, endPadding) =
        when (alignment) {
            Alignment.Start -> Dimensions.PanelPaddingHorizontal to halfScreenWidth
            Alignment.End -> halfScreenWidth to Dimensions.PanelPaddingHorizontal
            else -> Dimensions.PanelPaddingHorizontal to Dimensions.PanelPaddingHorizontal
        }
    val paddings = PaddingValues(start = startPadding, end = endPadding)
    val layoutDirection = LocalLayoutDirection.current
    return windowInsetsPadding(
        WindowInsets.safeDrawing
            .union(WindowInsets(top = statusBarHeightPx, bottom = bottomBarHeightPx))
            .union(
                WindowInsets(
                    left = paddings.calculateLeftPadding(layoutDirection),
                    right = paddings.calculateRightPadding(layoutDirection),
                )
            )
    )
}

object OverlayShade {
    object Elements {
        val Scrim = ElementKey("OverlayShadeScrim", contentPicker = LowestZIndexContentPicker)
    }

    object Colors {
        val ScrimBackground: Color
            @Composable
            @ReadOnlyComposable
            get() = Color(shadePanelScrimBehind(LocalContext.current))

        @Composable
        @ReadOnlyComposable
        fun panelBackground(transparencyEnabled: Boolean): Color {
            return Color(
                shadePanel(
                    context = LocalContext.current,
                    blurSupported = transparencyEnabled,
                    withScrim = false,
                )
            )
        }
    }

    object Dimensions {
        val PanelCornerRadius: Dp
            @Composable
            @ReadOnlyComposable
            get() = dimensionResource(R.dimen.overlay_shade_panel_shape_radius)

        val PanelPaddingHorizontal: Dp
            @Composable
            @ReadOnlyComposable
            get() = dimensionResource(R.dimen.shade_panel_margin_horizontal)

        val PanelWidth: Dp
            @Composable @ReadOnlyComposable get() = dimensionResource(R.dimen.shade_panel_width)

        /** Space between a PC's bar and a panel opened from it. */
        val PanelBarGap: Dp = 6.dp
    }

    @Composable
    fun rememberShadeExpansionMotion(isFullWidth: Boolean): VerticalExpandContainerSpec {
        val radius = Dimensions.PanelCornerRadius
        return remember(radius, isFullWidth) {
            VerticalExpandContainerSpec(isFloating = !isFullWidth, radius = radius)
        }
    }
}
