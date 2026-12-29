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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.graphics.Rect
import android.graphics.RectF
import android.view.ContextThemeWrapper
import android.view.View
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.RowScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.key
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.ShadeHighlightChip
import com.android.systemui.shade.ui.composable.VariableDayDate
import com.android.systemui.statusbar.pipeline.shared.ui.model.StartNotificationIcon
import com.android.systemui.statusbar.pipeline.shared.ui.model.StartNotificationIconsModel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.sp
import com.android.systemui.desktop.PcBarColors
import com.android.systemui.desktop.PcBarSettings
import com.android.systemui.desktop.PcMediaChipPlacement
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.clock.ClockModernization
import com.android.systemui.clock.ui.composable.Clock
import com.android.systemui.clock.ui.composable.ClockLegacy
import com.android.systemui.clock.ui.viewmodel.AmPmStyle
import com.android.systemui.clock.ui.viewmodel.ClockViewModel
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.desktop.bluetooth.ui.BluetoothBatteryIcons
import com.android.systemui.desktop.pcGlass
import com.android.systemui.desktop.pcGlassColor
import com.android.systemui.desktop.rememberPcGlass
import com.android.systemui.desktop.tray.ui.LinuxTrayChips
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.OverlayShade
import com.android.systemui.statusbar.chips.ui.compose.OngoingActivityChips
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder
import com.android.systemui.statusbar.phone.StatusBarLocation
import com.android.systemui.statusbar.phone.StatusIconContainer
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryWithPercent
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.quickactions.popups.StatusBarPopupChips
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.compose.QuickActionChipsContainer
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIcons
import com.android.systemui.statusbar.systemstatusicons.ui.compose.SystemStatusIconsLegacy
import com.android.systemui.statusbar.systemstatusicons.ui.compose.movableSystemStatusIconsLegacyAndroidView

object DesktopStatusBar {
    object Dimensions {
        val PaddingHorizontal: Dp
            @Composable @ReadOnlyComposable get() = OverlayShade.Dimensions.PanelPaddingHorizontal

        val ElementSpacing = 12.dp
        val ChipInternalSpacing = 6.dp
        val ChipHeight = 24.dp
    }
}

/**
 * Top level composable responsible for all UI shown for the Status Bar for DesktopMode. On a PC the
 * two bars layout gets a top bar over the wallpaper or the app, and the single bar the status
 * contents at the right of the taskbar, in the theme's colors (PcBarColors). [appHandles] are where
 * the full screen apps' handles are on the screen (Touch-first).
 */
@Composable
fun DesktopStatusBar(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    modifier: Modifier = Modifier,
    appHandles: List<Rect> = emptyList(),
) {
    val isDarkTheme = isSystemInDarkTheme()
    val areaDark = remember(isDarkTheme) { IsAreaDark { isDarkTheme } }
    val isSingleBar = rememberIsSingleBar()
    val isGlass = rememberPcGlass().value
    val opacity = rememberTopBarOpacity().value
    // A full screen app's handle sits under the top bar, which is at the screen's top left corner:
    // the bar drops its background while one shows, as the phone's status bar has none, so the
    // handle can be seen (#648).
    var topBarHeight by remember { mutableIntStateOf(0) }
    val isOverAppHandle = !isSingleBar && appHandles.any { !it.isEmpty && it.top < topBarHeight }
    // The top bar's contents follow the theme (not what is under them) while its background shows:
    // frosted, or at least half solid with the opacity slider (#577).
    val isTopBarTinted =
        !isSingleBar && !isOverAppHandle && (opacity?.let { it >= TINTED_OPACITY } ?: isGlass)
    val isThemed = isSingleBar || isTopBarTinted
    val colors =
        PcBarColors.of(isDarkTheme).let { if (isGlass || isTopBarTinted) it.asGlass() else it }
    CompositionLocalProvider(
        // On the frosted top bar the contents follow the theme too, as on the taskbar.
        LocalBarAreaDark provides areaDark.takeIf { isThemed },
        LocalPcBarColors provides colors,
    ) {
        if (isSingleBar) {
            // The status area grows with the taskbar's size (Settings > System > Taskbar).
            val density = LocalDensity.current
            val scale = PcBarSettings.taskbarScale(LocalContext.current)
            CompositionLocalProvider(
                LocalDensity provides Density(density.density * scale, density.fontScale)
            ) {
                SingleBarStatusBar(
                    viewModel = viewModel,
                    clockViewModelFactory = clockViewModelFactory,
                    statusBarIconController = statusBarIconController,
                    iconManagerFactory = iconManagerFactory,
                    iconViewStore = iconViewStore,
                    modifier = modifier,
                )
            }
        } else {
            TopBar(
                viewModel = viewModel,
                clockViewModelFactory = clockViewModelFactory,
                statusBarIconController = statusBarIconController,
                iconManagerFactory = iconManagerFactory,
                iconViewStore = iconViewStore,
                isGlass = isGlass,
                opacity = opacity,
                isOverAppHandle = isOverAppHandle,
                appHandles = appHandles,
                modifier = modifier.onSizeChanged { topBarHeight = it.height },
            )
        }
    }
}

/**
 * In the single bar the status contents sit on the taskbar, whose color follows the theme (light
 * theme, light taskbar), not on what the app or wallpaper at the top shows: the area under them is
 * dark exactly when the theme is. The top bar has no background of its own (#248): its contents
 * follow what is under them, like the phone's status bar.
 */
private val LocalBarAreaDark = staticCompositionLocalOf<IsAreaDark?> { null }

private val LocalPcBarColors = staticCompositionLocalOf { PcBarColors.of(isDarkTheme = false) }

@Composable
private fun HomeStatusBarViewModel.barAreaDark(): IsAreaDark = LocalBarAreaDark.current ?: areaDark

@Composable
private fun rememberIsSingleBar(): Boolean {
    val context = LocalContext.current
    return remember(context) { PcSingleBar.isEnabled(context) }
}

/**
 * The top bar of the two bars layout, without a background of its own: the wallpaper or the app
 * shows through and the contents take a light or dark tint for what is under them (#248). With
 * Transparency and blur on ([isGlass]) it is frosted, and its contents follow the theme. The time,
 * the date and the notifications at the left, the chips and the status icons at the right. The
 * media chip can sit in the middle instead (PcBarSettings.MEDIA_CHIP_CENTERED). Over an app handle
 * ([isOverAppHandle]) it has no background, and nothing of it goes on [appHandles].
 */
@Composable
private fun TopBar(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    isGlass: Boolean,
    opacity: Float?,
    isOverAppHandle: Boolean,
    appHandles: List<Rect>,
    modifier: Modifier = Modifier,
) {
    val isMediaChipCentered = rememberIsMediaChipCentered()
    val displayId = LocalContext.current.displayId
    val barColor = rememberTopBarGlassColor(displayId, opacity)
    // Transparency and blur: a frosted bar in the palette's tone, the screen behind it blurred.
    // With the opacity slider (#577) the tone takes its value and the blur goes with a clear or
    // solid bar, where it would show nothing.
    val glass =
        when {
            isOverAppHandle -> Modifier
            opacity == null -> if (isGlass) Modifier.pcGlass(barColor, 0.dp) else Modifier
            isGlass && opacity > 0f && opacity < 1f -> Modifier.pcGlass(barColor, 0.dp)
            else -> Modifier.background(barColor)
        }
    TopBarWithCenteredChip(
        isFallbackAtStart = viewModel.isNotificationsChipAtStart,
        appHandles = appHandles,
        // The media popup opens under the chip where the layout really put it.
        onChipPlaced = { isInTheMiddle ->
            PcMediaChipPlacement.report(displayId, isMediaChipCentered && isInTheMiddle)
        },
        modifier =
            modifier
                .fillMaxSize()
                .then(glass)
                .statusBarHover(viewModel),
        bar = { gapModifier ->
            TopBarRow(
                viewModel = viewModel,
                clockViewModelFactory = clockViewModelFactory,
                statusBarIconController = statusBarIconController,
                iconManagerFactory = iconManagerFactory,
                iconViewStore = iconViewStore,
                isMediaChipIncluded = !isMediaChipCentered,
                gapModifier = gapModifier,
            )
        },
        centeredChip = {
            if (isMediaChipCentered) {
                MediaChip(viewModel = viewModel)
            }
        },
    )
}

/**
 * The top bar's items in a row, with the media chip ([isMediaChipIncluded]) or without it, and
 * [gapModifier] on the free space between its groups.
 */
@Composable
private fun TopBarRow(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    isMediaChipIncluded: Boolean,
    gapModifier: Modifier,
) {
    // TODO(433589833): Update padding values to match UX specs.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            // TODO(b/478352392): Move this padding to clickable Row below (after applying the
            // clickable modifier), so it's included in the click target. Ref: b/494287030.
            Modifier.fillMaxSize().padding(start = DesktopStatusBar.Dimensions.PaddingHorizontal),
    ) {
        ClockAndDate(viewModel = viewModel, clockViewModelFactory = clockViewModelFactory)
        if (viewModel.isNotificationsChipAtStart) {
            // One area for everything about notifications: the ongoing activities (timer, call,
            // recording) and the media chip follow the notifications chip.
            Row(
                horizontalArrangement =
                    Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.Start),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = DesktopStatusBar.Dimensions.ChipInternalSpacing),
            ) {
                StartNotificationsChip(viewModel = viewModel)
                ActivityChips(
                    viewModel = viewModel,
                    iconViewStore = iconViewStore,
                    isMediaChipIncluded = isMediaChipIncluded,
                )
            }
        }
        Spacer(
            modifier =
                Modifier.weight(1f)
                    .then(gapModifier)
                    .clickable(onClick = viewModel::onSpacerClicked)
        )

        Row(
            horizontalArrangement =
                Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (viewModel.isSignOutButtonVisible) {
                SignOutButton(onSignOut = viewModel::onSignOut)
            }

            if (!viewModel.isNotificationsChipAtStart) {
                ActivityChips(
                    viewModel = viewModel,
                    iconViewStore = iconViewStore,
                    isMediaChipIncluded = isMediaChipIncluded,
                )
            }

            // The wrapper row prevents application of ElementSpacing between the chips. Instead,
            // they will internally allocate the same padding space to their touch targets.
            // TODO(b/489444201): Remove this wrapper and `spacedBy` above once all the elements in
            //  this row have expanded touch targets.
            Row {
                if (!viewModel.isNotificationsChipAtStart) {
                    NotificationsChip(viewModel = viewModel)
                }

                NetworkTrafficChip(areaDark = viewModel.barAreaDark())

                LinuxTrayChips(tray = viewModel.linuxTray, areaDark = viewModel.barAreaDark())

                ClipboardHistoryChip(areaDark = viewModel.barAreaDark())

                SoundChip(areaDark = viewModel.barAreaDark())

                QuickSettingsChip(
                    viewModel = viewModel,
                    statusBarIconController = statusBarIconController,
                    iconManagerFactory = iconManagerFactory,
                )
            }
        }
    }
}

/** Settings > System > Taskbar > Center the media player, followed live. */
@Composable
private fun rememberIsMediaChipCentered(): Boolean {
    val context = LocalContext.current
    val isCentered = remember(context) { PcBarSettings.mediaChipCentered(context) }
    val initial = remember(context) { PcBarSettings.isMediaChipCentered(context) }
    return isCentered.collectAsState(initial = initial).value
}

/**
 * The free space between the top bar's left and right groups, in the bar's coordinates, from where
 * both were last placed. It used to come from alignment lines read in the parent's measure, which
 * made Compose place the bar's row before the bar itself: SystemUI then crashed in a loop with
 * "LayoutNode not found in RectList" as soon as the two bars layout was on.
 */
private class TopBarGap {
    private var bar: LayoutCoordinates? = null
    private var spacer: LayoutCoordinates? = null

    /** Start and end of the gap, null until both have been placed. */
    var range by mutableStateOf<IntRange?>(null)
        private set

    fun onBarPlaced(coordinates: LayoutCoordinates) {
        bar = coordinates
        update()
    }

    fun onSpacerPlaced(coordinates: LayoutCoordinates) {
        spacer = coordinates
        update()
    }

    private fun update() {
        val bar = bar?.takeIf { it.isAttached } ?: return
        val spacer = spacer?.takeIf { it.isAttached } ?: return
        val box = bar.localBoundingBoxOf(spacer, clipBounds = false)
        val gap = box.left.roundToInt()..box.right.roundToInt()
        if (gap != range) range = gap
    }
}

/**
 * The top bar ([bar], which puts the modifier it gets on its free space) with [centeredChip] over
 * it, centered on the display, which the bar spans. The chip never covers the bar's left and right
 * groups: without room for it in the middle it goes next to the left group ([isFallbackAtStart])
 * or the right one, where the bar has it otherwise, as it does when an app handle ([appHandles], on
 * the screen, where the bar starts) is in the middle. [onChipPlaced] tells, each time the chip is
 * placed, whether it went in the middle.
 */
@Composable
private fun TopBarWithCenteredChip(
    isFallbackAtStart: Boolean,
    appHandles: List<Rect>,
    onChipPlaced: (isInTheMiddle: Boolean) -> Unit,
    modifier: Modifier,
    bar: @Composable (gapModifier: Modifier) -> Unit,
    centeredChip: @Composable () -> Unit,
) {
    val gap = remember { TopBarGap() }
    Layout(
        content = {
            Box(Modifier.layoutId(TopBarSlot.Bar).onPlaced(gap::onBarPlaced)) {
                bar(Modifier.onPlaced(gap::onSpacerPlaced))
            }
            Box(Modifier.layoutId(TopBarSlot.CenteredChip)) { centeredChip() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val bar = measurables.first { it.layoutId == TopBarSlot.Bar }.measure(constraints)
        val spacing = DesktopStatusBar.Dimensions.ElementSpacing.roundToPx()
        // Read here so a new gap measures the chip again.
        val range = gap.range
        val room = if (range != null) (range.last - range.first - 2 * spacing).coerceAtLeast(0) else 0
        val chip =
            measurables
                .first { it.layoutId == TopBarSlot.CenteredChip }
                .measure(Constraints(maxWidth = room, maxHeight = bar.height))
        layout(bar.width, bar.height) {
            bar.place(0, 0)
            // Always placed, even with no room yet (0 wide): a node measured and left unplaced is
            // what Compose's rect list trips on.
            val middleX = centeredX(bar.width, chip.width)
            val isInTheMiddle =
                range != null &&
                    isRoomInTheMiddle(bar.width, chip.width, range.first, range.last, spacing) &&
                    !isOnAppHandle(appHandles, middleX, chip.width, bar.height)
            val x =
                when {
                    range == null -> 0
                    isInTheMiddle -> middleX
                    isFallbackAtStart -> range.first + spacing
                    else -> range.last - spacing - chip.width
                }
            chip.place(x, (bar.height - chip.height) / 2)
            onChipPlaced(isInTheMiddle)
        }
    }
}

/** Where a chip [chipWidth] wide starts when centered on the bar. */
private fun centeredX(barWidth: Int, chipWidth: Int): Int = (barWidth - chipWidth) / 2

/** Whether a chip [chipWidth] wide at [x] of a bar [barHeight] tall would sit on an app handle. */
private fun isOnAppHandle(
    appHandles: List<Rect>,
    x: Int,
    chipWidth: Int,
    barHeight: Int,
): Boolean =
    appHandles.any { !it.isEmpty && it.top < barHeight && it.left < x + chipWidth && it.right > x }

/**
 * Whether a chip [chipWidth] wide fits centered on the bar, [spacing] away from both ends of the
 * gap between the bar's groups. Else it goes next to the group it falls back to.
 */
private fun isRoomInTheMiddle(
    barWidth: Int,
    chipWidth: Int,
    gapStart: Int,
    gapEnd: Int,
    spacing: Int,
): Boolean {
    val centered = centeredX(barWidth, chipWidth)
    return centered >= gapStart + spacing && centered + chipWidth <= gapEnd - spacing
}

/**
 * The frosted top bar's tone, which turns opaque while the focused window of [displayId] is
 * maximized, with that option on (PcBarSettings.OPAQUE_MAXIMIZED), as the taskbar does (Launcher3's
 * PcBar).
 */
@Composable
private fun rememberTopBarGlassColor(displayId: Int, opacity: Float? = null): Color {
    val context = LocalContext.current
    val tone = pcGlassColor(context, isSystemInDarkTheme())
    val color = opacity?.let { tone.copy(alpha = it) } ?: tone
    val isOpaque by
        remember(context, displayId) { PcBarSettings.opaqueForMaximized(context, displayId) }
            .collectAsState(initial = false)
    val alpha by
        animateFloatAsState(
            targetValue = if (isOpaque) 1f else color.alpha,
            animationSpec = tween(OPAQUE_DURATION_MS),
            label = "topBarOpacity",
        )
    return color.copy(alpha = alpha)
}

/** Settings > System > Taskbar > Top bar opacity, followed live: null while unset. */
@Composable
private fun rememberTopBarOpacity(): State<Float?> {
    val context = LocalContext.current
    val opacity = remember(context) { PcBarSettings.topBarOpacity(context) }
    val initial = remember(context) { PcBarSettings.readTopBarOpacity(context) }
    return opacity.collectAsState(initial = initial)
}

/** From this opacity on, the top bar's own background is what its contents sit on (#577). */
private const val TINTED_OPACITY = 0.5f

/** How long the bars take to turn opaque and back: the floating bar's move to the edge (Launcher3's PcBar). */
private const val OPAQUE_DURATION_MS = 220

private enum class TopBarSlot {
    Bar,
    CenteredChip,
}

/**
 * The single bar layout: the status contents at the right end of the taskbar (in the dock, of its
 * status area): the activity chips, the status icons in a pill, the time over the date and the
 * notifications. In the classic layout the taskbar's buttons follow.
 */
@Composable
private fun SingleBarStatusBar(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val isClassic = remember(context) { PcBarSettings.isClassicBar(context) }
    val isClockFirst =
        remember(context) { PcBarSettings.clockBeforeStatus(context) }
            .collectAsState(initial = PcBarSettings.isClockBeforeStatus(context))
            .value
    // One button for the shade: the status icons and the notifications open the quick settings
    // with the notifications above them (PcMergedShadeStartable).
    val isShadeOpen = viewModel.isQuickSettingsChipHighlighted || viewModel.isNotificationsChipHighlighted
    // Settings.Secure pc_separate_shade: each button opens and highlights its own panel.
    val isSeparate = remember(context) { PcBarSettings.isSeparateShade(context) }
    val onTrayClick =
        if (isSeparate) viewModel::onQuickSettingsChipClicked else viewModel::onMergedShadeChipClicked
    val onBellClick =
        if (isSeparate) viewModel::onNotificationIconChipClicked
        else viewModel::onMergedShadeChipClicked
    // Where the bell is on the screen: with the separate panels a swipe up from it opens the
    // notifications, from anywhere else the quick settings.
    val bellBounds = remember { RectF() }
    Row(
        horizontalArrangement =
            Arrangement.spacedBy(if (isClassic) 4.dp else 6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                // Measured without the window's width as a limit: the width it wants goes to the
                // window (PcSingleBar.reportContentWidth), and while the window is narrower the
                // contents keep their end, the notifications, in view.
                .layout { measurable, constraints ->
                    val placeable =
                        measurable.measure(
                            constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
                        )
                    val wanted = placeable.width
                    view.post { PcSingleBar.reportContentWidth(view, wanted) }
                    val width =
                        if (constraints.hasBoundedWidth) minOf(wanted, constraints.maxWidth)
                        else wanted
                    layout(width, placeable.height) { placeable.place(width - wanted, 0) }
                }
                .fillMaxHeight()
                .padding(end = if (isClassic) 4.dp else 0.dp)
                .detectSwipeUp { startRawX ->
                    viewModel.openPanelForSwipeUp(
                        isSeparate = isSeparate,
                        isFromBell = startRawX >= bellBounds.left && startRawX <= bellBounds.right,
                    )
                },
    ) {
        ActivityChips(viewModel = viewModel, iconViewStore = iconViewStore)
        ExtraChips(viewModel = viewModel)
        // Settings.Secure pc_clock_before_status: the clock goes before the status icons.
        if (isClockFirst) {
            TwoLineClock(viewModel = viewModel, clockViewModelFactory = clockViewModelFactory)
        }
        StatusTray(
            viewModel = viewModel,
            statusBarIconController = statusBarIconController,
            iconManagerFactory = iconManagerFactory,
            height = if (isClassic) 36.dp else 38.dp,
            spacing = if (isClassic) 12.dp else 10.dp,
            horizontalPadding = 12.dp,
            isHighlighted = if (isSeparate) viewModel.isQuickSettingsChipHighlighted else isShadeOpen,
            onClick = onTrayClick,
            // The quick settings open above it (OverlayShade): it needs where the button is.
            modifier =
                Modifier.onGloballyPositioned {
                    PcSingleBar.quickSettingsChipCenterPx = view.toScreenBounds(it).centerX()
                },
        )
        if (!isClockFirst) {
            TwoLineClock(viewModel = viewModel, clockViewModelFactory = clockViewModelFactory)
        }
        NotificationsButton(
            viewModel = viewModel,
            size = 40.dp,
            iconSize = 20.dp,
            badgeSize = 17.dp,
            badgeOffset = DpOffset((-3).dp, 3.dp),
            isHighlighted = if (isSeparate) viewModel.isNotificationsChipHighlighted else isShadeOpen,
            onClick = onBellClick,
            // With the separate panels the notifications open above it (OverlayShade).
            modifier =
                Modifier.onGloballyPositioned {
                    bellBounds.set(view.toScreenBounds(it))
                    PcSingleBar.notificationsChipCenterPx = bellBounds.centerX()
                },
        )
    }
}

/**
 * A swipe up from the single bar's status area opens the panels above it (#357), as on a phone a
 * swipe down from the status bar at the top does: the merged panel from anywhere, or with the
 * separate panels the notifications from the bell ([isFromBell]) and the quick settings from the
 * rest. As the button's click would, but it never closes a panel that is open.
 */
private fun HomeStatusBarViewModel.openPanelForSwipeUp(isSeparate: Boolean, isFromBell: Boolean) {
    val panel =
        when {
            !isSeparate ->
                SwipeUpPanel(
                    isOpen = isQuickSettingsChipHighlighted || isNotificationsChipHighlighted,
                    isClickable = isQuickSettingsChipClickable,
                    open = ::onMergedShadeChipClicked,
                )
            isFromBell ->
                SwipeUpPanel(
                    isOpen = isNotificationsChipHighlighted,
                    isClickable = isNotificationsChipClickable,
                    open = ::onNotificationIconChipClicked,
                )
            else ->
                SwipeUpPanel(
                    isOpen = isQuickSettingsChipHighlighted,
                    isClickable = isQuickSettingsChipClickable,
                    open = ::onQuickSettingsChipClicked,
                )
        }
    if (panel.isOpen || !panel.isClickable) return
    panel.open()
}

/** Where [coordinates], laid out in this view's window, are on the screen. */
private fun View.toScreenBounds(coordinates: LayoutCoordinates): RectF {
    val bounds = coordinates.boundsInWindow()
    return PcSingleBar.toScreen(this, RectF(bounds.left, bounds.top, bounds.right, bounds.bottom))
}

/** A panel a swipe up can open: whether it is open, whether its button takes clicks, and how. */
private class SwipeUpPanel(val isOpen: Boolean, val isClickable: Boolean, val open: () -> Unit)

/**
 * Calls [onSwipeUp] with where on the screen a touch swipe up started, once it moved up past the
 * touch slop, and keeps the rest of it from the buttons under it, so none is clicked. A mouse or
 * touchpad drag is left to them: it is a click, and the panels have their buttons. A swipe that
 * starts on an item that keeps its gestures (the sound icon, [StatusBarGestureClaim]) is left to it.
 */
private fun Modifier.detectSwipeUp(onSwipeUp: (startRawX: Float) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse) return@awaitEachGesture
            val startRawX = currentEvent.motionEvent?.rawX ?: return@awaitEachGesture
            val downTime = currentEvent.motionEvent?.downTime
            val slop = viewConfiguration.touchSlop
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) return@awaitEachGesture
                // The item claims the gesture on its down, after this saw it: checked from here.
                if (StatusBarGestureClaim.isClaimed(downTime)) return@awaitEachGesture
                val dx = abs(change.position.x - down.position.x)
                val up = down.position.y - change.position.y
                if (dx > slop && dx >= up) return@awaitEachGesture
                if (up > slop) {
                    event.changes.forEach { it.consume() }
                    break
                }
            }
            onSwipeUp(startRawX)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }

/**
 * The network traffic, the Linux apps' tray, the clipboard and the sound icon, before the status
 * icons.
 */
@Composable
private fun ExtraChips(viewModel: HomeStatusBarViewModel) {
    // The wrapper row keeps the spacing off the chips: they allocate it to their touch targets.
    Row {
        NetworkTrafficChip(areaDark = viewModel.barAreaDark())
        LinuxTrayChips(tray = viewModel.linuxTray, areaDark = viewModel.barAreaDark())
        ClipboardHistoryChip(areaDark = viewModel.barAreaDark())
        SoundChip(areaDark = viewModel.barAreaDark())
    }
}

/**
 * Reports where the clock is: a click opens the calendar above or below it. In the single bar the
 * window is not at the screen's corner, so the bounds are moved to the screen.
 */
@Composable
private fun Modifier.reportClockBounds(viewModel: HomeStatusBarViewModel): Modifier {
    val view = LocalView.current
    val isSingleBar = rememberIsSingleBar()
    return onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        val clockBounds = RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
        viewModel.onClockBoundsChanged(
            if (isSingleBar) PcSingleBar.toScreen(view, clockBounds) else clockBounds
        )
    }
}

@Composable
private fun rememberClockViewModel(clockViewModelFactory: ClockViewModel.Factory): ClockViewModel =
    rememberViewModel("HomeStatusBar.Clock") { clockViewModelFactory.create(AmPmStyle.Gone) }

@Composable
private fun ClockText(clockViewModel: ClockViewModel, color: Color, style: TextStyle) {
    if (ClockModernization.isEnabled) {
        Clock(clockViewModel = clockViewModel, textColor = color, textStyle = style)
    } else {
        ClockLegacy(textColor = color, onClick = null, textStyle = style)
    }
}

/** The single bar's time over the date, at the right. A click opens the calendar. */
@Composable
private fun TwoLineClock(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
) {
    val colors = LocalPcBarColors.current
    val clockViewModel = rememberClockViewModel(clockViewModelFactory)
    val style = MaterialTheme.typography.labelLarge
    // The whole height of the bar takes the click; hover and press show on a pill around the time
    // and date, like the status pill next to it, instead of a sharp rectangle (#370).
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.fillMaxHeight()
                .reportClockBounds(viewModel)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = viewModel::onClockClicked,
                ),
    ) {
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
            modifier =
                Modifier.clip(CircleShape)
                    .indication(interactionSource, LocalIndication.current)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            ClockText(
                clockViewModel,
                colors.text,
                style.copy(fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = clockViewModel.longerDateText,
                color = colors.muted,
                style =
                    style.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Normal),
                maxLines = 1,
            )
        }
    }
}

/**
 * The ongoing activity chips (timer, call, recording) and the quick action chips (media, unless
 * [isMediaChipIncluded] is false).
 */
@Composable
private fun ActivityChips(
    viewModel: HomeStatusBarViewModel,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    isMediaChipIncluded: Boolean = true,
) {
    val chipsVisibilityModel = viewModel.ongoingActivityChips
    if (chipsVisibilityModel.areChipsAllowed) {
        OngoingActivityChips(
            chips = chipsVisibilityModel.chips,
            iconViewStore = iconViewStore,
            onChipBoundsChanged = viewModel::onChipBoundsChanged,
            modifier = Modifier.sysUiResTagContainer(),
        )
    }

    if (StatusBarPopupChips.isEnabled) {
        QuickActionChipsContainer(
            chips = viewModel.popupChips.filter { isMediaChipIncluded || !it.isMediaChip() },
            isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
        )
    }
}

/** The media chip alone, for the middle of the top bar. */
@Composable
private fun MediaChip(viewModel: HomeStatusBarViewModel) {
    if (!StatusBarPopupChips.isEnabled) return
    QuickActionChipsContainer(
        chips = viewModel.popupChips.filter { it.isMediaChip() },
        isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
    )
}

private fun QuickActionChipModel.isMediaChip(): Boolean = chipId == QuickActionChipId.MediaControl

/** The notifications button: a bell with the number of notifications in a badge. */
@Composable
private fun NotificationsButton(
    viewModel: HomeStatusBarViewModel,
    size: Dp,
    iconSize: Dp,
    badgeSize: Dp,
    badgeOffset: DpOffset,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPcBarColors.current
    val notifications = viewModel.startNotificationIcons
    val count = notifications.icons.size + notifications.overflowCount
    val contentDescription = stringResource(R.string.accessibility_notification_bell)
    Box(modifier = modifier.size(size)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.fillMaxSize()
                    .clip(CircleShape)
                    .background(if (isHighlighted) colors.chip else Color.Transparent)
                    .semantics { this.contentDescription = contentDescription }
                    .sysuiResTag("notificationIcons")
                    .clickable(enabled = viewModel.isNotificationsChipClickable, onClick = onClick),
        ) {
            StatusBarIcon(
                icon = Icon.Resource(resId = R.drawable.ic_notification_bell, contentDescription = null),
                tint = colors.text,
                iconHeightDp = iconSize,
            )
        }
        if (count > 0) {
            NotificationCountBadge(
                count = count,
                size = badgeSize,
                modifier = Modifier.align(Alignment.TopEnd).offset(badgeOffset.x, badgeOffset.y),
            )
        }
    }
}

/** How many notifications there are, on an orange badge outlined in the bar's color. */
@Composable
private fun NotificationCountBadge(count: Int, size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalPcBarColors.current
    val shape = RoundedCornerShape(size / 2)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .heightIn(min = size)
                .widthIn(min = size)
                .background(colors.badge, shape)
                .border(2.dp, colors.surface, shape)
                .padding(horizontal = 4.dp),
    ) {
        Text(
            text = if (count > MAX_BADGE_COUNT) "$MAX_BADGE_COUNT+" else count.toString(),
            color = colors.badgeText,
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (size < 16.dp) 10.sp else 11.sp,
                    lineHeight = if (size < 16.dp) 11.sp else 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
            maxLines = 1,
        )
    }
}

private const val MAX_BADGE_COUNT = 99

/**
 * The status icons and the battery in one pill, in the bar's button color. A click opens the quick
 * settings ([onClick]).
 */
@Composable
private fun StatusTray(
    viewModel: HomeStatusBarViewModel,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    height: Dp,
    spacing: Dp,
    horizontalPadding: Dp,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPcBarColors.current
    val shape = RoundedCornerShape(height / 2)
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .height(height)
                .clip(shape)
                .background(if (isHighlighted) colors.chipHover else colors.chip)
                .sysuiResTag("statusIcons")
                .clickable(enabled = viewModel.isQuickSettingsChipClickable, onClick = onClick)
                .padding(horizontal = horizontalPadding),
    ) {
        PowerStatusIcon(tint = colors.text)
        if (SystemStatusIconsInCompose.isEnabled) {
            SystemStatusIcons(
                viewModelFactory = viewModel.systemStatusIconsViewModelFactory,
                tint = colors.text,
                systemStatusIconBlocklistInteractor = viewModel.systemStatusIconBlockListInteractor,
            )
        } else {
            val localContext = LocalContext.current
            val iconContainer =
                remember(localContext, iconManagerFactory) {
                    StatusIconContainer(
                        ContextThemeWrapper(localContext, R.style.Theme_SystemUI),
                        null,
                    )
                }
            val iconManager =
                remember(iconContainer) {
                    iconManagerFactory.create(iconContainer, StatusBarLocation.HOME)
                }

            val movableContent =
                remember(iconManager) { movableSystemStatusIconsLegacyAndroidView(iconManager) }

            SystemStatusIconsLegacy(
                statusBarIconController = statusBarIconController,
                iconContainer = iconContainer,
                iconManager = iconManager,
                useExpandedFormat = true,
                foregroundColor = colors.text.toArgb(),
                backgroundColor = colors.chip.toArgb(),
                isSingleCarrier = true,
                isMicCameraIndicationEnabled = true,
                isPrivacyChipEnabled = true,
                isTransitioning = false,
                isLocationIndicationEnabled = true,
                content = movableContent,
            )
        }

        // The batteries of the Bluetooth devices sit between the status icons and the
        // computer's own battery (#357).
        BluetoothBatteryIcons(devices = viewModel.bluetoothBatteries, tint = colors.text)

        val batteryViewModel =
            rememberViewModel("DesktopStatusBar.BatteryViewModel") {
                viewModel.unifiedBatteryViewModel.create()
            }
        // A desktop PC has no battery: no icon instead of an empty one with a question mark.
        if (batteryViewModel.isBatteryPresent) {
            // The percent next to the icon is the "Battery percentage" setting, shown the way the
            // phone status bar shows it.
            val areaDark = viewModel.barAreaDark()
            BatteryWithPercent(
                viewModel = batteryViewModel,
                isDarkProvider = { areaDark },
                showPercent = batteryViewModel.isBatteryPercentSettingEnabled,
            )
        }
    }
}

/**
 * The clock and the date. A click opens the calendar, or the shade. In the single bar the window is
 * not at the screen's corner, so the bounds the calendar anchors to are moved to the screen.
 */
@Composable
private fun ClockAndDate(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
) {
    val view = LocalView.current
    val isSingleBar = rememberIsSingleBar()
    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
    ) { tint ->
        Row(
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ElementSpacing,
                    Alignment.Start,
                ),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInWindow()
                        // The calendar opens under the bar, not under the clock's text: the text
                        // sits inside the bar, so its bottom edge is above the bar's.
                        val barBounds = coordinates.findRootCoordinates().boundsInWindow()
                        val clockBounds =
                            RectF(
                                bounds.left,
                                bounds.top,
                                bounds.right,
                                if (isSingleBar) bounds.bottom else barBounds.bottom,
                            )
                        viewModel.onClockBoundsChanged(
                            if (isSingleBar) PcSingleBar.toScreen(view, clockBounds)
                            else clockBounds
                        )
                    }
                    // Hover and press show on a pill, like the bar's other chips, instead of a
                    // sharp rectangle over the clock (#370).
                    .heightIn(min = DesktopStatusBar.Dimensions.ChipHeight)
                    .clip(CircleShape)
                    .clickable(onClick = viewModel::onClockClicked)
                    .padding(horizontal = DesktopStatusBar.Dimensions.ChipInternalSpacing),
        ) {
            val clockViewModel =
                rememberViewModel("HomeStatusBar.Clock") {
                    clockViewModelFactory.create(AmPmStyle.Gone)
                }
            val textStyle = MaterialTheme.typography.labelLargeEmphasized

            if (ClockModernization.isEnabled) {
                Clock(clockViewModel = clockViewModel, textColor = tint, textStyle = textStyle)
            } else {
                ClockLegacy(textColor = tint, onClick = null, textStyle = textStyle)
            }

            VariableDayDate(
                longerDateText = clockViewModel.longerDateText,
                shorterDateText = clockViewModel.shorterDateText,
                textColor = tint,
                textStyle = textStyle,
            )
        }
    }
}

@Composable
private fun NotificationsChip(viewModel: HomeStatusBarViewModel, modifier: Modifier = Modifier) {
    val chipHighlightModel =
        if (viewModel.isNotificationsChipHighlighted) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(
        highlightModel = chipHighlightModel,
        isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
    ) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent ->
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                else -> chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
            }
        val contentDescription =
            LocalContext.current.getString(R.string.accessibility_notification_bell)

        ShadeHighlightChip(
            modifier =
                modifier
                    .height(DesktopStatusBar.Dimensions.ChipHeight)
                    .widthIn(min = DesktopStatusBar.Dimensions.ChipHeight)
                    .semantics { this.contentDescription = contentDescription }
                    .sysuiResTag("notificationIcons"),
            onClick = viewModel::onNotificationIconChipClicked,
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .padding(
                        // Divide by two, since the spacing between this chip and the next one is
                        // divided among the corresponding touch targets.
                        end = DesktopStatusBar.Dimensions.ElementSpacing / 2
                    ),
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.CenterHorizontally,
                ),
            includePadding = false,
            isClickable = viewModel.isNotificationsChipClickable,
        ) {
            NotificationBell(
                isMarked = viewModel.hasStatusBarNotifications,
                tint = tint,
                chipHighlightModel = chipHighlightModel,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
    }
}

/** The bell, with the unread dot when [isMarked]. */
@Composable
private fun NotificationBell(
    isMarked: Boolean,
    tint: Color,
    chipHighlightModel: ChipHighlightModel,
    modifier: Modifier = Modifier,
) {
    if (!isMarked) {
        StatusBarIcon(
            icon = Icon.Resource(resId = R.drawable.ic_notification_bell, contentDescription = null),
            tint = tint,
            modifier = modifier,
        )
        return
    }
    Box(modifier = modifier) {
        StatusBarIcon(
            icon =
                Icon.Resource(
                    resId = R.drawable.ic_notification_bell_unread_base,
                    contentDescription = null,
                ),
            tint = tint,
        )
        StatusBarIcon(
            icon =
                Icon.Resource(
                    resId = R.drawable.ic_notification_bell_unread_dot,
                    contentDescription = null,
                ),
            tint = if (chipHighlightModel is ChipHighlightModel.Transparent) Color.Unspecified else tint,
        )
    }
}

/**
 * The notifications chip next to the clock: the icons of the notifying apps, and how many more
 * there are, or a bell when there are none. A click opens the notifications shade.
 */
@Composable
private fun StartNotificationsChip(
    viewModel: HomeStatusBarViewModel,
    modifier: Modifier = Modifier,
) {
    val chipHighlightModel =
        if (viewModel.isNotificationsChipHighlighted) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(
        highlightModel = chipHighlightModel,
        isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
    ) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent ->
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                else -> chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
            }
        val contentDescription = stringResource(R.string.accessibility_notification_bell)
        val notificationIcons = viewModel.startNotificationIcons

        ShadeHighlightChip(
            modifier =
                modifier
                    .height(DesktopStatusBar.Dimensions.ChipHeight)
                    .widthIn(min = DesktopStatusBar.Dimensions.ChipHeight)
                    .semantics { this.contentDescription = contentDescription }
                    .sysuiResTag("startNotificationIcons"),
            onClick = viewModel::onNotificationIconChipClicked,
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.CenterHorizontally,
                ),
            isClickable = viewModel.isNotificationsChipClickable,
        ) {
            if (notificationIcons.hasIcons) {
                NotificationAppIcons(notificationIcons = notificationIcons, tint = tint)
            } else {
                // Silent notifications have no status bar icon: the bell gets its dot for them.
                NotificationBell(
                    isMarked = viewModel.hasAnyNotifications,
                    tint = tint,
                    chipHighlightModel = chipHighlightModel,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}

/** The icons of the first notifications, then "+N" for the rest. */
@Composable
private fun RowScope.NotificationAppIcons(
    notificationIcons: StartNotificationIconsModel,
    tint: Color,
) {
    notificationIcons.icons.forEach { notificationIcon ->
        key(notificationIcon.notifKey) {
            NotificationAppIcon(
                notificationIcon = notificationIcon,
                tint = tint,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
    }
    if (notificationIcons.overflowCount > 0) {
        Text(
            text =
                stringResource(
                    R.string.desktop_status_bar_more_notifications,
                    notificationIcons.overflowCount,
                ),
            color = tint,
            style = MaterialTheme.typography.labelLargeEmphasized,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
    }
}

/** The status bar icon of one notification, loaded as the user who got it. */
@Composable
private fun NotificationAppIcon(
    notificationIcon: StartNotificationIcon,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val drawable =
        remember(notificationIcon, context) {
            notificationIcon.icon.loadDrawableAsUser(context, notificationIcon.userId)
        } ?: return
    StatusBarIcon(
        icon = Icon.Loaded(drawable = drawable, contentDescription = null),
        tint = tint,
        modifier = modifier,
    )
}

@Composable
private fun QuickSettingsChip(
    viewModel: HomeStatusBarViewModel,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    modifier: Modifier = Modifier,
    isMergedWithNotifications: Boolean = false,
) {
    val isHighlighted =
        viewModel.isQuickSettingsChipHighlighted ||
            (isMergedWithNotifications && viewModel.isNotificationsChipHighlighted)
    val chipHighlightModel =
        if (isHighlighted) {
            ChipHighlightModel.Strong
        } else {
            ChipHighlightModel.Transparent
        }

    WithAdaptiveTint(
        highlightModel = chipHighlightModel,
        isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
    ) { tint ->
        val (hoverColor, rippleColor) =
            when (chipHighlightModel) {
                is ChipHighlightModel.Transparent ->
                    tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER) to
                        tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE)
                else -> chipHighlightModel.hoverBackgroundColor to chipHighlightModel.rippleColor
            }

        ShadeHighlightChip(
            modifier =
                modifier.height(DesktopStatusBar.Dimensions.ChipHeight).sysuiResTag("statusIcons"),
            onClick =
                if (isMergedWithNotifications) viewModel::onMergedShadeChipClicked
                else viewModel::onQuickSettingsChipClicked,
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .padding(
                        // Divide by two, since the spacing between this chip and the previous one
                        // is divided among the corresponding touch targets.
                        start = DesktopStatusBar.Dimensions.ElementSpacing / 2,
                        end = DesktopStatusBar.Dimensions.PaddingHorizontal,
                    ),
            backgroundColor = chipHighlightModel.backgroundColor,
            hoverBackgroundColor = hoverColor,
            rippleColor = rippleColor,
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.Start,
                ),
            isClickable = viewModel.isQuickSettingsChipClickable,
        ) {
            if (isMergedWithNotifications) {
                // The bell, with the unread dot, is the notifications' part of the button.
                NotificationBell(
                    isMarked = viewModel.hasStatusBarNotifications,
                    tint = tint,
                    chipHighlightModel = chipHighlightModel,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            PowerStatusIcon(tint = tint)
            if (SystemStatusIconsInCompose.isEnabled) {
                SystemStatusIcons(
                    viewModelFactory = viewModel.systemStatusIconsViewModelFactory,
                    tint = tint,
                    modifier = modifier,
                    systemStatusIconBlocklistInteractor =
                        viewModel.systemStatusIconBlockListInteractor,
                )
            } else {
                val localContext = LocalContext.current
                val iconContainer =
                    remember(localContext, iconManagerFactory) {
                        StatusIconContainer(
                            ContextThemeWrapper(localContext, R.style.Theme_SystemUI),
                            null,
                        )
                    }
                val iconManager =
                    remember(iconContainer) {
                        iconManagerFactory.create(iconContainer, StatusBarLocation.HOME)
                    }

                val movableContent =
                    remember(iconManager) { movableSystemStatusIconsLegacyAndroidView(iconManager) }

                SystemStatusIconsLegacy(
                    statusBarIconController = statusBarIconController,
                    iconContainer = iconContainer,
                    iconManager = iconManager,
                    useExpandedFormat = true,
                    foregroundColor = tint.toArgb(),
                    backgroundColor = ChipHighlightModel.Strong.backgroundColor.toArgb(),
                    isSingleCarrier = true,
                    isMicCameraIndicationEnabled = true,
                    isPrivacyChipEnabled = true,
                    isTransitioning = false,
                    isLocationIndicationEnabled = true,
                    content = movableContent,
                )
            }

            // The batteries of the Bluetooth devices sit between the status icons and the
            // computer's own battery (#357).
            BluetoothBatteryIcons(devices = viewModel.bluetoothBatteries, tint = tint)

            val isDarkTheme = isSystemInDarkTheme()
            val batteryDarkProvider: IsAreaDark =
                when (chipHighlightModel) {
                    ChipHighlightModel.Strong -> IsAreaDark { !isDarkTheme }
                    ChipHighlightModel.Transparent -> viewModel.barAreaDark()
                    ChipHighlightModel.Weak -> viewModel.barAreaDark()
                }
            val batteryViewModel =
                rememberViewModel("DesktopStatusBar.BatteryViewModel") {
                    viewModel.unifiedBatteryViewModel.create()
                }
            // A desktop PC has no battery: no icon instead of an empty one with a question mark.
            if (batteryViewModel.isBatteryPresent) {
                // The percent next to the icon is the "Battery percentage" setting, shown the way
                // the phone status bar shows it.
                BatteryWithPercent(
                    viewModel = batteryViewModel,
                    isDarkProvider = { batteryDarkProvider },
                    showPercent = batteryViewModel.isBatteryPercentSettingEnabled,
                )
            }
        }
    }
}

/**
 * The power symbol, first of the status icons: the button that holds them opens the panel with the
 * power options, and this tells people they are there. Settings can hide it
 * (PcBarSettings.POWER_ICON, #648).
 */
@Composable
private fun PowerStatusIcon(tint: Color) {
    val context = LocalContext.current
    val isShown =
        remember(context) { PcBarSettings.powerIconShown(context) }
            .collectAsState(initial = PcBarSettings.isPowerIconShown(context))
            .value
    if (!isShown) return
    StatusBarIcon(
        icon =
            Icon.Resource(
                resId = R.drawable.ic_qs_footer_power,
                contentDescription =
                    ContentDescription.Resource(R.string.pc_status_power_options_description),
            ),
        tint = tint,
    )
}

@Composable
private fun SignOutButton(onSignOut: () -> Unit) {
    Button(
        onClick = onSignOut,
        contentPadding = PaddingValues(horizontal = DesktopStatusBar.Dimensions.ElementSpacing / 2),
        modifier = Modifier.heightIn(min = DesktopStatusBar.Dimensions.ChipHeight),
    ) {
        Icon(
            icon =
                IconModel.Resource(
                    com.android.internal.R.drawable.ic_logout,
                    contentDescription = null,
                ),
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(com.android.internal.R.string.global_action_logout),
            modifier = Modifier.wrapContentHeight(unbounded = true),
        )
    }
}

/** Smallest pointer move over the status bar that is reported again. */
private val StatusBarHoverReportThreshold = 8.dp

/**
 * Reports where a mouse hovers the status bar to [viewModel], in window coordinates, which are the
 * display's: the desktop status bar window sits at the display's top left corner.
 */
@Composable
private fun Modifier.statusBarHover(viewModel: HomeStatusBarViewModel): Modifier {
    val coordinates = remember { mutableStateOf<LayoutCoordinates?>(null) }
    return onGloballyPositioned { coordinates.value = it }
        .pointerInput(viewModel) {
            val reporter = StatusBarHoverReporter(StatusBarHoverReportThreshold.toPx())
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    onStatusBarHoverEvent(event, reporter, coordinates.value, viewModel)
                }
            }
        }
}

private fun onStatusBarHoverEvent(
    event: PointerEvent,
    reporter: StatusBarHoverReporter,
    coordinates: LayoutCoordinates?,
    viewModel: HomeStatusBarViewModel,
) {
    val change = event.changes.firstOrNull() ?: return
    if (change.type != PointerType.Mouse) return
    when (event.type) {
        PointerEventType.Enter,
        PointerEventType.Move -> {
            val position = coordinates?.localToWindow(change.position) ?: change.position
            if (!reporter.shouldReportMove(position.x, position.y)) return
            viewModel.onStatusBarHoverChanged(position.x, position.y, isHovering = true)
        }
        PointerEventType.Exit -> {
            if (!reporter.shouldReportExit()) return
            viewModel.onStatusBarHoverChanged(0f, 0f, isHovering = false)
        }
    }
}
