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

package com.android.systemui.desktop

import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemProperties
import android.os.UserHandle
import android.provider.Settings
import android.view.CrossWindowBlurListeners
import android.view.Display
import java.util.Locale
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The options of the PC's bar that live next to the single bar (Settings > System): the media chip
 * and the classic layout. All are Settings.Secure integers of the current user.
 */
object PcBarSettings {
    /** The media player chip (and its popup) on the bar. On when unset. */
    const val MEDIA_CHIP = "pc_media_chip"

    /**
     * The media chip in the middle of the two bars layout's top bar, centered on the display,
     * instead of next to the date. Where the middle has no room for it, it stays next to the date.
     * Off when unset.
     */
    const val MEDIA_CHIP_CENTERED = "pc_media_chip_centered"

    /**
     * The clock before the status icons (network and the rest) in the single bar's status area,
     * leaving the clipboard first and the notifications bell last, instead of after them. On when
     * unset.
     */
    const val CLOCK_BEFORE_STATUS = "pc_clock_before_status"

    /**
     * The classic layout of the single bar: the apps button and the icons start at the left edge,
     * the status contents sit before the 3 navigation buttons at the right end. Off when unset.
     */
    const val CLASSIC_BAR = "pc_classic_bar"

    /**
     * The notifications and the quick settings as two panels in the single bar (and its classic
     * layout), each opened from its own button, instead of one column from one button. Off when
     * unset. Read once per process: SystemUI restarts when it changes ([PcSingleBarRestartStartable]).
     */
    const val SEPARATE_SHADE = "pc_separate_shade"

    /**
     * Heads-up notifications (DesktopHeadsUpCardsWindow) follow the single bar (and its classic
     * layout and dock) to the bottom: they appear above the bar at the right end, where its panels
     * open, instead of at the top right of the screen (#478). The two bars layout keeps them at the
     * top, under its top bar. Settings' PcHeadsUpFollowBarPreferenceController keeps the same name.
     * Read each time the cards' window opens, so a change applies to the next card. On when unset.
     */
    const val HEADS_UP_FOLLOW_BAR = "pc_heads_up_follow_bar"

    /**
     * Dock mode of the bar: the taskbar floats above the screen edge, centered and as wide as what
     * it holds (in the single bar, SystemUI's status too). The classic layout ignores it. Off when
     * unset.
     */
    const val DOCK = "pc_bar_dock"

    /**
     * The single bar and the docks float 6 dp above the screen's edge, rounded. Off puts them on
     * the edge with no gap. The classic layout and the two bars' edge to edge taskbar never float.
     * On when unset.
     */
    const val FLOATING = "pc_bar_floating"

    /**
     * A floating bar sits on the edge, like an edge to edge bar, while the focused window of its
     * display is maximized, and floats again when none is. Needs [FLOATING]. Off when unset.
     */
    const val ATTACH_MAXIMIZED = "pc_bar_attach_maximized"

    /**
     * The bars lose their transparency while the focused window of their display is maximized
     * ([ATTACHED]), as dash-to-panel does: the taskbar in any layout, and the top bar of the two
     * bars. Only with Transparency and blur on ([UI_BLUR]), since the bars are opaque without it.
     * Followed live. Launcher3's PcBar keeps the same name. Off when unset.
     */
    const val OPAQUE_MAXIMIZED = "pc_bar_opaque_maximized"

    /**
     * Settings.System, written by the shell (PcBarAttachReporter): 1 while the focused window of
     * the display is maximized. One per display, see [attachedKey]. Launcher3's PcBar keeps the same
     * name: change both together.
     */
    const val ATTACHED = "pc_bar_attached"

    @JvmStatic fun attachedKey(displayId: Int): String = keyOfDisplay(ATTACHED, displayId)

    /**
     * The built-in display keeps the plain key; any other display's key ends with its id. For what
     * the bars report while they run, which follows the display while it is connected. Launcher3's
     * PcBar builds the same keys.
     */
    private fun keyOfDisplay(name: String, displayId: Int): String =
        if (displayId == Display.DEFAULT_DISPLAY) name else "${name}_$displayId"

    private val NOT_IN_KEY = Regex("[^a-z0-9_]")

    /**
     * The Settings.Secure name of the taskbar's option [name] for [displayId] (#486): the auto
     * hide ([TASKBAR_AUTO_HIDE]) and the size ([TASKBAR_SIZE]) are each display's own. The
     * built-in display keeps the plain name, so what was set before stays; any other display adds
     * its uniqueId, which stays the same across boots and plugs, unlike its displayId. A display
     * with no value of its own takes the plain one ([readDisplayOption]). Launcher3's
     * PcDisplaySettings, the shell's DisplayLayout and Settings' PcTaskbarDisplays build the same
     * names.
     */
    @JvmStatic
    fun displayOptionKey(context: Context, name: String, displayId: Int): String {
        if (displayId == Display.DEFAULT_DISPLAY) return name
        val uniqueId =
            context.getSystemService(DisplayManager::class.java)?.getDisplay(displayId)?.uniqueId
                ?: return name
        return "${name}_${uniqueId.lowercase(Locale.ROOT).replace(NOT_IN_KEY, "_")}"
    }

    /** The option [name] of [displayId]: its own value, else the plain one, else [default]. */
    private fun readDisplayOption(
        context: Context,
        name: String,
        displayId: Int,
        default: Int,
    ): Int {
        val resolver = context.contentResolver
        val key = displayOptionKey(context, name, displayId)
        val own = Settings.Secure.getStringForUser(resolver, key, UserHandle.USER_CURRENT)
        return own?.toIntOrNull()
            ?: Settings.Secure.getIntForUser(resolver, name, default, UserHandle.USER_CURRENT)
    }

    /** Whether the Settings.Secure name [key] is the option [name] of some display. */
    @JvmStatic
    fun isDisplayOptionKey(key: String?, name: String): Boolean =
        key != null && (key == name || key.startsWith("${name}_"))

    /**
     * Size of the taskbar (Settings > System > Taskbar): 0 normal, 1 large (1.25x), 2 larger
     * (1.5x). The bar, its buttons and icons grow by [taskbarScale]. Each display keeps its own
     * ([displayOptionKey]). Launcher3's PcBarSize and the shell's DisplayLayout keep the same
     * table: change them together. Normal when unset.
     */
    const val TASKBAR_SIZE = "pc_taskbar_size"

    private val TASKBAR_SCALES = mapOf(0 to 1f, 1 to 1.25f, 2 to 1.5f)

    @JvmStatic
    @JvmOverloads
    fun readTaskbarSize(context: Context, user: Int = UserHandle.USER_CURRENT): Int =
        Settings.Secure.getIntForUser(context.contentResolver, TASKBAR_SIZE, 0, user)

    /** The size of the taskbar of [displayId], which each display keeps ([displayOptionKey]). */
    @JvmStatic
    fun readDisplayTaskbarSize(context: Context, displayId: Int): Int =
        readDisplayOption(context, TASKBAR_SIZE, displayId, 0)

    /** The factor of the taskbar's size on the display of [context]. */
    @JvmStatic
    fun taskbarScale(context: Context): Float =
        TASKBAR_SCALES[readDisplayTaskbarSize(context, context.displayId)] ?: 1f

    /**
     * Settings.System, written by the launcher's taskbar in the single bar's dock: distance in
     * pixels from the screen's right edge to the end of the dock's status area, where the status
     * window ends.
     */
    const val DOCK_STATUS_END_PX = "pc_dock_status_end_px"

    /**
     * Settings.System, written by the launcher's taskbar in the single bar (not its dock, not the
     * classic layout): the screen x in pixels where its app icons end, or 0. The status area grows
     * from the bar's right end toward the centered icons, and its media chip keeps clear of them
     * (QuickActionChipsContainer). One per display, like [DOCK_STATUS_END_PX]; Launcher3's PcBar
     * keeps the same name.
     */
    const val SINGLE_BAR_APPS_RIGHT_PX = "pc_single_bar_apps_right_px"

    /**
     * Auto hide of the taskbar: it hides until the pointer reaches the screen's bottom edge, and
     * reserves no space while hidden. In the single bar and its classic layout it hides the whole
     * bar, SystemUI's status window with it. Each display keeps its own ([displayOptionKey]). Off
     * when unset. Launcher3, the shell's DisplayLayout and the crash guard (PcBarCrashGuard) read
     * the same name: change them together.
     */
    const val TASKBAR_AUTO_HIDE = "pc_taskbar_autohide"

    /**
     * Auto hide of the top bar of the two bars layout: it hides until the pointer reaches the
     * screen's top edge, and reserves no space while hidden. The single bar has no top bar and
     * ignores it. Off when unset.
     *
     * Both replace pc_bar_autohide, which hid the two bars together: the settings database copies
     * its value to each of them once, when it upgrades (SettingsProvider, version 239), and keeps
     * it.
     */
    const val TOP_BAR_AUTO_HIDE = "pc_top_bar_autohide"

    /**
     * Settings.System, written by the launcher's taskbar while its auto hide is on: 1 while the
     * taskbar is shown over the apps, 0 while it is hidden. The status window of the single bar on
     * the same display follows it ([barRevealedKey]).
     */
    const val BAR_REVEALED = "pc_bar_revealed"

    /**
     * Settings.System, written by the launcher's taskbar: width in pixels of the 3 navigation
     * buttons with the space after them, measured where they are laid out. The classic layout puts
     * the status window right before them.
     */
    const val NAV_WIDTH_PX = "pc_nav_width_px"

    /**
     * Settings.Secure, written by SystemUI: width in pixels of the status window in the classic
     * layout. The taskbar keeps its app icons out of that area.
     */
    const val STATUS_WIDTH_PX = "pc_status_width_px"

    /**
     * Settings.Secure, written by SystemUI while CapivaConnect's switch is on: the phone as the
     * taskbar's CapivaConnect button shows it. [PHONE_BADGE_NONE] without a paired phone (or before
     * CapivaConnect answered), [PHONE_BADGE_AWAY] while the paired phone is out of reach,
     * [PHONE_BADGE_CONNECTED] while connected with an unknown battery, else the phone's battery
     * from 0 to 100. Launcher3's PcPhoneButton keeps a copy of these values: change both together.
     */
    const val PHONE_HUB_BADGE = "pc_phone_hub_badge"
    const val PHONE_BADGE_NONE = -1
    const val PHONE_BADGE_AWAY = -2
    const val PHONE_BADGE_CONNECTED = -3

    /** The 3 buttons are another width at each display's density: one key per display (#486). */
    @JvmStatic fun navWidthKey(displayId: Int): String = keyOfDisplay(NAV_WIDTH_PX, displayId)

    @JvmStatic
    fun readNavWidthPx(context: Context, displayId: Int): Int =
        Settings.System.getIntForUser(
            context.contentResolver,
            navWidthKey(displayId),
            0,
            UserHandle.USER_CURRENT,
        )

    /**
     * Settings.System, written by the single bar's status window when the pointer leaves it
     * upwards: the time of that exit (SystemClock.uptimeMillis), so each exit is a change. The
     * launcher's auto hidden taskbar hides as when the pointer leaves the taskbar itself: the
     * pointer moved onto this window from the taskbar, and only SystemUI sees it leave (#313).
     */
    const val STATUS_EXIT = "pc_bar_status_exit"

    /** Each display's taskbar hides on its own: the exit goes to that display's (#486). */
    @JvmStatic
    fun writeStatusExit(context: Context, displayId: Int) {
        Settings.System.putLongForUser(
            context.contentResolver,
            keyOfDisplay(STATUS_EXIT, displayId),
            android.os.SystemClock.uptimeMillis(),
            UserHandle.USER_CURRENT,
        )
    }

    /** The status area is another width at each display's density: one key per display (#486). */
    @JvmStatic
    fun writeStatusWidthPx(context: Context, displayId: Int, width: Int) {
        Settings.Secure.putIntForUser(
            context.contentResolver,
            keyOfDisplay(STATUS_WIDTH_PX, displayId),
            width,
            UserHandle.USER_CURRENT,
        )
    }

    /**
     * Settings.System, written by the launcher's taskbar of another display when it adds its
     * window: the time it did. There the taskbar is a navigation bar panel, in the layer of the
     * single bar's status window, and of two windows in a layer the one added last is on top: the
     * status window goes back on top on each change (#486). Launcher3's PcBar keeps the same name.
     */
    const val TASKBAR_ADDED = "pc_taskbar_added"

    @JvmStatic fun taskbarAddedKey(displayId: Int): String = keyOfDisplay(TASKBAR_ADDED, displayId)

    private fun read(
        context: Context,
        name: String,
        default: Int,
        user: Int = UserHandle.USER_CURRENT,
    ): Boolean = Settings.Secure.getIntForUser(context.contentResolver, name, default, user) != 0

    @JvmStatic fun isMediaChipEnabled(context: Context): Boolean = read(context, MEDIA_CHIP, 1)

    @JvmStatic
    fun isMediaChipCentered(context: Context): Boolean = read(context, MEDIA_CHIP_CENTERED, 0)

    @JvmStatic
    fun isClockBeforeStatus(context: Context): Boolean = read(context, CLOCK_BEFORE_STATUS, 1)

    /** [isClockBeforeStatus], again on every change of the setting. */
    fun clockBeforeStatus(context: Context): Flow<Boolean> =
        observe(context, CLOCK_BEFORE_STATUS) { isClockBeforeStatus(context) }

    @JvmStatic
    @JvmOverloads
    fun isTaskbarAutoHide(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        read(context, TASKBAR_AUTO_HIDE, 0, user)

    /** The auto hide of the taskbar of [displayId], each display's own ([displayOptionKey]). */
    @JvmStatic
    fun isTaskbarAutoHideOnDisplay(context: Context, displayId: Int): Boolean =
        readDisplayOption(context, TASKBAR_AUTO_HIDE, displayId, 0) != 0

    /** The top bar's auto hide, where the layout has a top bar: not the single bar. */
    @JvmStatic
    @JvmOverloads
    fun isTopBarAutoHide(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        !PcSingleBar.isEnabled(context, user) && read(context, TOP_BAR_AUTO_HIDE, 0, user)

    /** The separate panels, where the layout has the combined one: the single bar. */
    @JvmStatic
    @JvmOverloads
    fun isSeparateShade(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        PcSingleBar.isEnabled(context, user) && read(context, SEPARATE_SHADE, 0, user)

    /** Whether heads-up notifications sit above the bar at the bottom: [HEADS_UP_FOLLOW_BAR]. */
    @JvmStatic
    @JvmOverloads
    fun isHeadsUpAtBottom(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        PcSingleBar.isEnabled(context, user) && read(context, HEADS_UP_FOLLOW_BAR, 1, user)

    /** Whether the bar floats where the layout allows it ([FLOATING], on when unset). */
    @JvmStatic
    @JvmOverloads
    fun isFloatingEnabled(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        read(context, FLOATING, 1, user)

    /** Whether a floating bar attaches to the edge for a maximized window. */
    @JvmStatic
    @JvmOverloads
    fun isAttachMaximized(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        read(context, ATTACH_MAXIMIZED, 0, user) && isFloating(context, user)

    @JvmStatic
    @JvmOverloads
    fun isOpaqueMaximized(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        read(context, OPAQUE_MAXIMIZED, 0, user)

    /**
     * Whether the bars of [displayId] are opaque now ([OPAQUE_MAXIMIZED] on, and the focused window
     * maximized), again on every change of either.
     */
    fun opaqueForMaximized(context: Context, displayId: Int): Flow<Boolean> =
        combine(
                observe(context, OPAQUE_MAXIMIZED) { isOpaqueMaximized(context) },
                observeUri(context, Settings.System.getUriFor(attachedKey(displayId))) {
                    isAttached(context, displayId)
                },
            ) { isOn, isMaximized ->
                isOn && isMaximized
            }
            .distinctUntilChanged()

    /** Whether the focused window of [displayId] is maximized now ([ATTACHED]). */
    @JvmStatic
    fun isAttached(context: Context, displayId: Int): Boolean =
        Settings.System.getIntForUser(
            context.contentResolver,
            attachedKey(displayId),
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    /** The dock, where the layout uses it: not the classic one. */
    @JvmStatic
    @JvmOverloads
    fun isDock(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        read(context, DOCK, 0, user) && !isClassicBar(context, user)

    @JvmStatic
    fun readDockStatusEndPx(context: Context, displayId: Int): Int =
        Settings.System.getIntForUser(
            context.contentResolver,
            dockStatusEndKey(displayId),
            0,
            UserHandle.USER_CURRENT,
        )

    /** The dock is centered, so its status end is another distance on each display (#283). */
    @JvmStatic
    fun dockStatusEndKey(displayId: Int): String = keyOfDisplay(DOCK_STATUS_END_PX, displayId)

    @JvmStatic
    fun singleBarAppsRightKey(displayId: Int): String =
        keyOfDisplay(SINGLE_BAR_APPS_RIGHT_PX, displayId)

    /**
     * [SINGLE_BAR_APPS_RIGHT_PX] of the display, again on every change of it; 0 while the launcher
     * has not said, or in a layout where the icons make room for the status area themselves.
     */
    fun singleBarAppsRightPx(context: Context, displayId: Int): Flow<Int> {
        val key = singleBarAppsRightKey(displayId)
        val current = {
            Settings.System.getIntForUser(context.contentResolver, key, 0, UserHandle.USER_CURRENT)
        }
        return callbackFlow {
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(current())
                        }
                    }
                context.contentResolver.registerContentObserver(
                    Settings.System.getUriFor(key),
                    false,
                    observer,
                    UserHandle.USER_ALL,
                )
                trySend(current())
                awaitClose { context.contentResolver.unregisterContentObserver(observer) }
            }
            .conflate()
            .distinctUntilChanged()
    }

    /**
     * Height in dp of the taskbar's bar at normal size, as the launcher draws it (Launcher3's
     * PcBarMode): 50 for the classic layout, 52 for the two bars' edge to edge taskbar, 56 for the
     * floating ones.
     */
    @JvmStatic
    fun barHeightDp(context: Context): Int =
        when {
            isClassicBar(context) -> 50
            PcSingleBar.isEnabled(context) || isDock(context) -> 56
            else -> 52
        }

    /** Height in pixels of the taskbar's bar with the chosen size, rounded as the launcher does. */
    @JvmStatic
    fun barHeightPx(context: Context): Int =
        Math.round(
            barHeightDp(context) * taskbarScale(context) * context.resources.displayMetrics.density
        )

    /**
     * The single bar and the docks float 6 dp above the screen's bottom edge, as the launcher's
     * PcBarMode.bottomGapDp has it. The status window sits on that bar: with another gap it sits
     * off the bar's vertical center.
     */
    @JvmStatic
    fun bottomGapDp(context: Context): Int = if (isFloating(context)) 6 else 0

    /** The bar floats: the single bar or a dock, with [FLOATING] on. */
    @JvmStatic
    @JvmOverloads
    fun isFloating(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        !isClassicBar(context, user) &&
            (PcSingleBar.isEnabled(context, user) || isDock(context, user)) &&
            isFloatingEnabled(context, user)

    /**
     * The single bar (not docked): the status window keeps the bar's 10 dp inset and 8 dp padding
     * from the screen's right edge.
     */
    const val SINGLE_BAR_STATUS_END_DP = 18

    /** Each display's taskbar reports its own ([BAR_REVEALED], #486). */
    @JvmStatic fun barRevealedKey(displayId: Int): String = keyOfDisplay(BAR_REVEALED, displayId)

    @JvmStatic
    fun isBarRevealed(context: Context, displayId: Int): Boolean =
        Settings.System.getIntForUser(
            context.contentResolver,
            barRevealedKey(displayId),
            0,
            UserHandle.USER_CURRENT,
        ) != 0

    /** The classic layout is part of the single bar: without it the option does nothing. */
    @JvmStatic
    @JvmOverloads
    fun isClassicBar(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        PcSingleBar.isEnabled(context, user) && read(context, CLASSIC_BAR, 0, user)

    /**
     * Transparency and blur of a PC's bars and panels (Settings > System > Taskbar): translucent
     * surfaces with what is behind them blurred, only behind them. On when unset. Launcher3 reads
     * it too (Modules.provideWindowBlurState): change both together.
     */
    const val UI_BLUR = "pc_ui_blur"

    @JvmStatic fun isUiBlur(context: Context): Boolean = read(context, UI_BLUR, 1)

    /** [isUiBlur], again on every change of the setting. */
    fun uiBlur(context: Context): Flow<Boolean> = observe(context, UI_BLUR) { isUiBlur(context) }

    /**
     * Whether a PC's bars and panels are translucent over a blur: [isUiBlur], and the system
     * renders window blurs (ro.surface_flinger.supports_background_blur, not turned off by Reduce
     * blur effects, battery saver or the thermal state). Again on every change of either.
     */
    fun glass(context: Context): Flow<Boolean> =
        combine(uiBlur(context), windowBlursEnabled()) { setting, blurs -> setting && blurs }
            .distinctUntilChanged()

    /** [glass] now, read at once: what a popup draws in its first frame, before [glass] answers. */
    fun isGlass(context: Context): Boolean =
        isUiBlur(context) &&
            CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled &&
            isBlurAllowed()

    /** Whether the system renders window blurs now, again on every change. */
    private fun windowBlursEnabled(): Flow<Boolean> =
        callbackFlow {
                val listeners = CrossWindowBlurListeners.getInstance()
                val listener = Consumer<Boolean> { trySend(it && isBlurAllowed()) }
                listeners.addListener(Executor { it.run() }, listener)
                trySend(listeners.isCrossWindowBlurEnabled && isBlurAllowed())
                awaitClose { listeners.removeListener(listener) }
            }
            .conflate()
            .distinctUntilChanged()

    // As SystemUI's own blurs (WindowRootViewBlurRepository): not on low end graphics, nor in tests.
    private fun isBlurAllowed(): Boolean =
        CrossWindowBlurListeners.CROSS_WINDOW_BLUR_SUPPORTED &&
            ActivityManager.isHighEndGfx() &&
            !SystemProperties.getBoolean("persist.sysui.disableBlur", false)

    /**
     * How opaque the top bar of the two bars layout is, 0 to 100 percent (Settings > System >
     * Taskbar, #577): from clear, with no blur, to solid. Unset keeps the bar as it was (frosted
     * with [UI_BLUR] on, clear with it off). The opaque-when-maximized option still turns the bar
     * solid while a window is maximized.
     */
    const val TOP_BAR_OPACITY = "pc_top_bar_opacity"

    /** The top bar's opacity, 0 to 1, or null while the setting is unset. */
    @JvmStatic
    fun readTopBarOpacity(context: Context): Float? =
        Settings.Secure.getIntForUser(
                context.contentResolver,
                TOP_BAR_OPACITY,
                -1,
                UserHandle.USER_CURRENT,
            )
            .takeIf { it >= 0 }
            ?.let { it.coerceAtMost(100) / 100f }

    /** [readTopBarOpacity], again on every change of the setting. */
    fun topBarOpacity(context: Context): Flow<Float?> =
        callbackFlow {
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(readTopBarOpacity(context))
                        }
                    }
                context.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(TOP_BAR_OPACITY),
                    false,
                    observer,
                    UserHandle.USER_ALL,
                )
                trySend(readTopBarOpacity(context))
                awaitClose { context.contentResolver.unregisterContentObserver(observer) }
            }
            .conflate()
            .distinctUntilChanged()

    /** [isMediaChipEnabled], again on every change of the setting. */
    fun mediaChipEnabled(context: Context): Flow<Boolean> =
        observe(context, MEDIA_CHIP) { isMediaChipEnabled(context) }

    /** [isMediaChipCentered], again on every change of the setting. */
    fun mediaChipCentered(context: Context): Flow<Boolean> =
        observe(context, MEDIA_CHIP_CENTERED) { isMediaChipCentered(context) }

    /** [current] value of the Settings.Secure [name], again on every change of it. */
    private fun observe(context: Context, name: String, current: () -> Boolean): Flow<Boolean> =
        observeUri(context, Settings.Secure.getUriFor(name), current)

    /** [current] value of the setting at [uri], again on every change of it. */
    private fun observeUri(context: Context, uri: Uri, current: () -> Boolean): Flow<Boolean> =
        callbackFlow {
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(current())
                        }
                    }
                context.contentResolver.registerContentObserver(uri, false, observer, UserHandle.USER_ALL)
                trySend(current())
                awaitClose { context.contentResolver.unregisterContentObserver(observer) }
            }
            .conflate()
            .distinctUntilChanged()
}
