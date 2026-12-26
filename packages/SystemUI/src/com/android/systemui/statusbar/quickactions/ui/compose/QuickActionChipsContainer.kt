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

package com.android.systemui.statusbar.quickactions.ui.compose

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.ui.compose.load
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.PcBarColors
import com.android.systemui.desktop.PcBarSettings
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.ShadeHighlightChip
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberChronometerState
import com.android.systemui.statusbar.pipeline.shared.ui.composable.DesktopStatusBar
import com.android.systemui.statusbar.pipeline.shared.ui.composable.WithAdaptiveTint
import com.android.systemui.statusbar.quickactions.shared.model.ChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.flowOf

/** Container view that holds all right hand side chips in the status bar. */
@Composable
fun QuickActionChipsContainer(
    chips: List<QuickActionChipModel>,
    isDarkProvider: (Rect) -> Boolean,
    modifier: Modifier = Modifier,
) {
    //    TODO(b/385353140): Add padding and spacing for this container according to UX specs.
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing),
        ) {
            chips.forEach { chip ->
                when (chip) {
                    is QuickActionChipModel.LaunchChip -> {
                        Launch(chip = chip, isDarkProvider = isDarkProvider)
                    }
                    is QuickActionChipModel.PopupChip -> {
                        Popup(chip = chip, isDarkProvider = isDarkProvider)
                    }
                    is QuickActionChipModel.Hidden -> {}
                }
            }
        }
    }
}

@Composable
private fun Launch(chip: QuickActionChipModel.LaunchChip, isDarkProvider: (Rect) -> Boolean) {
    val context = LocalContext.current
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }
    val chipHighlightModel =
        if (chip.isSelected) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(highlightModel = chipHighlightModel, isDarkProvider = isDarkProvider) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent -> {
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                }
                else -> {
                    chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
                }
            }

        ShadeHighlightChip(
            modifier =
                Modifier.height(DesktopStatusBar.Dimensions.ChipHeight)
                    .widthIn(min = DesktopStatusBar.Dimensions.ChipHeight)
                    .contentDescription(chip.contentDescription)
                    .sysuiResTag(chip.chipId.value),
            onClick = { chip.onClick(context) },
            clickTargetModifier = Modifier.fillMaxHeight(),
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.CenterHorizontally,
                ),
            includePadding = false,
        ) {
            when (val content = chip.chipContent) {
                is ChipContent.IconOnly ->
                    StatusBarIcon(
                        icon = content.icon,
                        tint = tint,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                // A word (the keyboard's language, "EN") reads like the clock next to it: the
                // clock's type and ink, on the pill's hover and press.
                is ChipContent.Text ->
                    Text(
                        text = content.text,
                        color = if (isSingleBar && !chip.isSelected) singleBarClockInk() else tint,
                        style = clockTextStyle(isSingleBar),
                        maxLines = 1,
                        modifier =
                            Modifier.padding(
                                horizontal = DesktopStatusBar.Dimensions.ChipInternalSpacing
                            ),
                    )
                is ChipContent.Timer -> {
                    val timerState =
                        rememberChronometerState(
                            chronometer = content.chronometer,
                            timeSource = content.timeSource,
                        )
                    timerState.currentTimeText?.let {
                        Text(text = it, color = tint, style = chipTextStyle)
                    }
                }
            }
        }
    }
}

/** The single bar clock's ink: the taskbar's text color for the theme (PcBarColors). */
@Composable
private fun singleBarClockInk(): Color = PcBarColors.of(isSystemInDarkTheme()).text

/**
 * The clock's text style: the time of the single bar's clock, or the top bar's clock and date
 * (DesktopStatusBar's TwoLineClock and ClockAndDate).
 */
@Composable
private fun clockTextStyle(isSingleBar: Boolean): TextStyle =
    if (isSingleBar) {
        MaterialTheme.typography.labelLarge.copy(
            fontSize = 14.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    } else {
        MaterialTheme.typography.labelLargeEmphasized
    }

private val chipTextStyle
    @Composable
    get() =
        LocalTextStyle.current.copy(
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle =
                LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
        )

@Composable
private fun Popup(
    chip: QuickActionChipModel.PopupChip,
    isDarkProvider: (Rect) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val boundsCache = remember { RectF() }
    // From window to anchor (screen, for the single bar) x, and the media chip's resting part.
    val windowToAnchorX = remember { floatArrayOf(0f) }
    val mediaRestSpan = remember { floatArrayOf(Float.NaN, Float.NaN) }
    val view = LocalView.current
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }

    val positionedModifier =
        modifier.onGloballyPositioned { coordinates ->
            val boundsInWindow = coordinates.boundsInWindow()
            boundsCache.set(
                boundsInWindow.left,
                boundsInWindow.top,
                boundsInWindow.right,
                boundsInWindow.bottom,
            )
            // The single bar's window is not at the screen's corner, the popups are placed on it.
            if (isSingleBar) {
                boundsCache.set(PcSingleBar.toScreen(view, boundsCache))
                // Its window is as high as the bar: the popups open above the bar, not over it,
                // so the chip's top becomes the window's (the bar's) top.
                boundsCache.top -= boundsInWindow.top
            }
            windowToAnchorX[0] = boundsCache.left - boundsInWindow.left
        }

    val equalizer = chip.equalizer
    val title = (chip.chipContent as? ChipContent.Text)?.text
    if (equalizer != null && title != null) {
        val room = rememberSingleBarChipRoom()
        // The bar's own ink (black on a light bar, white on a dark one), as the clock has.
        WithAdaptiveTint(
            highlightModel = ChipHighlightModel.Transparent,
            isDarkProvider = isDarkProvider,
            modifier = positionedModifier.then(room.modifier),
        ) { ink ->
            MediaTitleChip(
                title = title,
                equalizer = equalizer,
                ink = ink,
                isSelected = chip.isPopupShown,
                contentDescription = chip.contentDescription,
                onClick = {
                    chip.togglePopup(
                        context,
                        mediaAnchor(boundsCache, mediaRestSpan, windowToAnchorX[0]),
                    )
                },
                controls = chip.hoverIcons.orEmpty(),
                onRestPlaced = { left, right ->
                    mediaRestSpan[0] = left
                    mediaRestSpan[1] = right
                },
                maxWidth = room.maxWidth,
            )
        }
    } else if (chip.chipId == QuickActionChipId.ShareScreenPrivacyIndicator) {
        QuickActionChip(
            modifier = positionedModifier,
            isSelected = chip.isPopupShown,
            chipContent = chip.chipContent,
            icons = chip.icons,
            colors = chip.colors,
            contentDescription = chip.contentDescription,
            onClick = { chip.togglePopup(context, RectF(boundsCache)) },
            cornerRadius = 16.dp,
            horizontalPadding = PaddingValues(horizontal = 8.dp),
        )
    } else {
        QuickActionChip(
            modifier = positionedModifier,
            isSelected = chip.isPopupShown,
            chipContent = chip.chipContent,
            icons = chip.icons,
            colors = chip.colors,
            contentDescription = chip.contentDescription,
            onClick = { chip.togglePopup(context, RectF(boundsCache)) },
            hoverIcons = chip.hoverIcons,
            isTitleChip = chip.isTitleChip,
            trailingIcons = chip.trailingIcons,
        )
    }
}

/**
 * The width the media chip may take ([maxWidth]) and the [modifier] that measures it, on the
 * chip's own layout.
 */
private class SingleBarChipRoom(val maxWidth: Dp, val modifier: Modifier)

/**
 * In the single bar the status area grows from the bar's right end toward the taskbar's app
 * icons, which stay centered: nothing else keeps them apart, so the media chip, the one part of
 * the area that can give up width, takes at most its own width and the room left between the
 * area's left end (after the live update chips before it) and the icons' end, which the launcher
 * publishes (PcBarSettings.SINGLE_BAR_APPS_RIGHT_PX). Unlimited in the two bars, the classic
 * layout and the dock, whose taskbar makes room for the status area, and until the launcher said.
 */
@Composable
private fun rememberSingleBarChipRoom(): SingleBarChipRoom {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val appsRight by
        remember(context) {
                val isPlainSingleBar =
                    PcSingleBar.isEnabled(context) &&
                        !PcBarSettings.isClassicBar(context) &&
                        !PcBarSettings.isDock(context)
                if (isPlainSingleBar) {
                    PcBarSettings.singleBarAppsRightPx(context, context.displayId)
                } else {
                    flowOf(0)
                }
            }
            .collectAsState(initial = 0)
    // The chip's width and the status area's left end on the screen, from the last layout.
    var chipWidthPx by remember { mutableIntStateOf(0) }
    var areaFarEdgePx by remember { mutableStateOf<Int?>(null) }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val modifier = Modifier.onGloballyPositioned { coordinates ->
        chipWidthPx = coordinates.size.width
        areaFarEdgePx = statusAreaFarEdgeOnScreen(coordinates, view, isRtl)
    }
    val areaFarEdge = areaFarEdgePx
    if (appsRight <= 0 || areaFarEdge == null) return SingleBarChipRoom(Dp.Infinity, modifier)
    val gapPx = with(density) { AppsGap.roundToPx() }
    // The area sits at the left edge in RTL and grows to the right, toward the icons' left end.
    val freePx = if (isRtl) appsRight - areaFarEdge else areaFarEdge - appsRight
    val roomPx = (chipWidthPx + freePx - gapPx).coerceAtLeast(0)
    return SingleBarChipRoom(with(density) { roomPx.toDp() }, modifier)
}

/**
 * The screen x where the single bar's status area ends on the side that faces the icons: its left
 * end, or its right end in RTL, where the window sits at the left edge. Its row is the nearest
 * layout around [chip] that reaches the window's end edge (the area keeps its end there, and its
 * other end may be out of the window while the window catches up with a wider area).
 */
private fun statusAreaFarEdgeOnScreen(chip: LayoutCoordinates, view: View, isRtl: Boolean): Int {
    val root = chip.findRootCoordinates()
    val rootX = root.positionInWindow().x
    val windowRight = rootX + root.size.width - 1f
    var area = chip.parentLayoutCoordinates ?: root
    while (
        if (isRtl) area.positionInWindow().x > rootX + 1f
        else area.positionInWindow().x + area.size.width < windowRight
    ) {
        area = area.parentLayoutCoordinates ?: break
    }
    val origin = IntArray(2).also(view::getLocationOnScreen)
    val edge = if (isRtl) area.positionInWindow().x + area.size.width else area.positionInWindow().x
    return (origin[0] + edge - rootX).roundToInt()
}

/** Between the taskbar's app icons and the status area. */
private val AppsGap = 8.dp

/**
 * The media popup's anchor: the chip as it is at rest. A click with the pointer comes while its
 * buttons are out, and they slide back in once the pointer moves to the popup, so the popup is
 * placed on the chip without them.
 */
private fun mediaAnchor(bounds: RectF, restSpan: FloatArray, windowToAnchorX: Float): RectF {
    val anchor = RectF(bounds)
    if (restSpan[0].isNaN()) return anchor
    anchor.left = restSpan[0] + windowToAnchorX
    anchor.right = restSpan[1] + windowToAnchorX
    return anchor
}

@Composable
private fun Modifier.contentDescription(description: ContentDescription?): Modifier {
    val resolvedDescription = description?.load() ?: return this
    return this.semantics { contentDescription = resolvedDescription }
}
