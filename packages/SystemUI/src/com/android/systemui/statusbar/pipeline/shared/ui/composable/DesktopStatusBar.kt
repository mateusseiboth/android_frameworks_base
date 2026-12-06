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

import android.graphics.RectF
import android.view.ContextThemeWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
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
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.desktop.tray.ui.LinuxTrayChips
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.OverlayShade
import com.android.systemui.shade.ui.composable.ShadeHighlightChip
import com.android.systemui.shade.ui.composable.VariableDayDate
import com.android.systemui.statusbar.chips.ui.compose.OngoingActivityChips
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder
import com.android.systemui.statusbar.phone.StatusBarLocation
import com.android.systemui.statusbar.phone.StatusIconContainer
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryWithPercent
import com.android.systemui.statusbar.pipeline.shared.ui.model.StartNotificationIcon
import com.android.systemui.statusbar.pipeline.shared.ui.model.StartNotificationIconsModel
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.quickactions.popups.StatusBarPopupChips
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

// TODO(b/343358983): Add support for color themes in this composable.
/** Top level composable responsible for all UI shown for the Status Bar for DesktopMode. */
@Composable
fun DesktopStatusBar(
    viewModel: HomeStatusBarViewModel,
    clockViewModelFactory: ClockViewModel.Factory,
    statusBarIconController: StatusBarIconController,
    iconManagerFactory: TintedIconManager.Factory,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
    modifier: Modifier = Modifier,
) {
    if (rememberIsSingleBar()) {
        SingleBarStatusBar(
            viewModel = viewModel,
            clockViewModelFactory = clockViewModelFactory,
            statusBarIconController = statusBarIconController,
            iconManagerFactory = iconManagerFactory,
            iconViewStore = iconViewStore,
            modifier = modifier,
        )
        return
    }

    // TODO(433589833): Update padding values to match UX specs.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            // TODO(b/478352392): Move this padding to clickable Row below (after applying the
            // clickable modifier), so it's included in the click target. Ref: b/494287030.
            modifier
                .fillMaxSize()
                .statusBarHover(viewModel)
                .padding(start = DesktopStatusBar.Dimensions.PaddingHorizontal),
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
                ActivityChips(viewModel = viewModel, iconViewStore = iconViewStore)
            }
        }
        Spacer(modifier = Modifier.weight(1f).clickable(onClick = viewModel::onSpacerClicked))

        Row(
            horizontalArrangement =
                Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (viewModel.isSignOutButtonVisible) {
                SignOutButton(onSignOut = viewModel::onSignOut)
            }

            if (!viewModel.isNotificationsChipAtStart) {
                ActivityChips(viewModel = viewModel, iconViewStore = iconViewStore)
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

                QuickSettingsChip(
                    viewModel = viewModel,
                    statusBarIconController = statusBarIconController,
                    iconManagerFactory = iconManagerFactory,
                )
            }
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
                        val clockBounds =
                            RectF(bounds.left, bounds.top, bounds.right, bounds.bottom)
                        viewModel.onClockBoundsChanged(
                            if (isSingleBar) PcSingleBar.toScreen(view, clockBounds)
                            else clockBounds
                        )
                    }
                    .clickable(onClick = viewModel::onClockClicked),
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

/**
 * In the single bar the status bar's contents sit on the taskbar, whose background follows the
 * theme (light theme, light taskbar), not on whatever the app or wallpaper at the top shows: the
 * area under them is dark exactly when the theme is.
 */
private val LocalSingleBarAreaDark = staticCompositionLocalOf<IsAreaDark?> { null }

@Composable
private fun HomeStatusBarViewModel.barAreaDark(): IsAreaDark =
    LocalSingleBarAreaDark.current ?: areaDark

@Composable
private fun rememberIsSingleBar(): Boolean {
    val context = LocalContext.current
    return remember(context) { PcSingleBar.isEnabled(context) }
}

/**
 * The single bar layout: the status bar's contents at the bottom right end of the taskbar, the
 * activity chips, the notifications chip, the Linux tray, the clipboard and the status icons, then
 * the clock and the date at the very end.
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
    val isDarkTheme = isSystemInDarkTheme()
    val areaDark = remember(isDarkTheme) { IsAreaDark { isDarkTheme } }
    CompositionLocalProvider(LocalSingleBarAreaDark provides areaDark) {
    Row(
        horizontalArrangement =
            Arrangement.spacedBy(DesktopStatusBar.Dimensions.ElementSpacing, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                // Measured without the window's width as a limit: the width it wants goes to the
                // window (PcSingleBar.reportContentWidth), and while the window is narrower the
                // contents keep their end, the clock, in view.
                .layout { measurable, constraints ->
                    val placeable =
                        measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                    val wanted = placeable.width
                    view.post { PcSingleBar.reportContentWidth(view, wanted) }
                    val width = if (constraints.hasBoundedWidth) minOf(wanted, constraints.maxWidth) else wanted
                    layout(width, placeable.height) { placeable.place(width - wanted, 0) }
                }
                .fillMaxHeight()
                .padding(end = DesktopStatusBar.Dimensions.PaddingHorizontal),
    ) {
        ActivityChips(viewModel = viewModel, iconViewStore = iconViewStore)

        // The wrapper row keeps ElementSpacing off the chips, they allocate it to their touch
        // targets (see DesktopStatusBar).
        Row {
            NetworkTrafficChip(areaDark = viewModel.barAreaDark())

            LinuxTrayChips(tray = viewModel.linuxTray, areaDark = viewModel.barAreaDark())

            ClipboardHistoryChip(areaDark = viewModel.barAreaDark())

            // One button for the notifications and the status icons, like Windows 11.
            QuickSettingsChip(
                viewModel = viewModel,
                statusBarIconController = statusBarIconController,
                iconManagerFactory = iconManagerFactory,
                isMergedWithNotifications = true,
            )
        }

        ClockAndDate(viewModel = viewModel, clockViewModelFactory = clockViewModelFactory)
    }
    }
}

/** The ongoing activity chips (timer, call, recording) and the quick action chips (media). */
@Composable
private fun ActivityChips(
    viewModel: HomeStatusBarViewModel,
    iconViewStore: NotificationIconContainerViewBinder.IconViewStore?,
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
            chips = viewModel.popupChips,
            isDarkProvider = viewModel.barAreaDark()::isDarkTheme,
        )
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

    val view = LocalView.current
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
                    .sysuiResTag("notificationIcons")
                    // The single bar's shade opens above the bell: it needs where the bell is.
                    .onGloballyPositioned {
                        val bounds = it.boundsInWindow()
                        PcSingleBar.notificationsChipStartPx =
                            PcSingleBar.toScreen(
                                    view,
                                    RectF(bounds.left, bounds.top, bounds.right, bounds.bottom),
                                )
                                .left
                    },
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
