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

import android.app.ActivityThread
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.RectF
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserAction
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * The single bar layout of a PC (Settings.Secure pc_single_bar): no bar at the top, the status
 * bar's contents sit at the bottom right end of the taskbar and the shade opens from there. Read
 * once per process: SystemUI restarts when the setting changes ([PcSingleBarRestartStartable]).
 */
object PcSingleBar {
    const val SETTING = "pc_single_bar"

    @JvmStatic
    @JvmOverloads
    fun isEnabled(context: Context, user: Int = UserHandle.USER_CURRENT): Boolean =
        Settings.Secure.getIntForUser(context.contentResolver, SETTING, 0, user) != 0

    /**
     * The single bar and top bar auto hide values the status bar window of this process was made
     * with, or null before it is made. The window reads them once, when SystemUI starts, which can
     * be on the login screen (user 0) before the switch to the person; [PcSingleBarRestartStartable]
     * compares the person's layout with these, not with a later read (#531).
     */
    @Volatile
    @JvmStatic
    var windowMadeWith: Pair<Boolean, Boolean>? = null

    /**
     * Whether this is a PC (android.hardware.type.pc), whatever the bar layout. Not the screen
     * width: the display size setting moves smallestScreenWidthDp below 600 on a PC's own screen
     * (a Surface Pro 9 at a large display size), and the PC's panels stay where they are.
     */
    @JvmStatic
    fun isPc(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PC)

    /** [isPc] for code that has no context at hand: SystemUI's own application. */
    @JvmStatic
    fun isPcDevice(): Boolean = ActivityThread.currentApplication()?.let(::isPc) == true

    /** [isEnabled] for code that has no context at hand: SystemUI's own application. */
    @JvmStatic
    fun isEnabledInProcess(): Boolean =
        ActivityThread.currentApplication()?.let { isEnabled(it) } == true

    /**
     * The swipe that closes a shade panel. The single bar's panels open from the bottom of the
     * screen, above their button, so a swipe down closes them; elsewhere AOSP's swipe up, for
     * panels that come down from the top.
     */
    @JvmStatic
    fun findPanelHideSwipe(): UserAction = if (isEnabledInProcess()) Swipe.Down else Swipe.Up

    private val widthListeners = WeakHashMap<View, (Int) -> Unit>()

    /**
     * The status bar window of the single bar is as wide as its contents want to be. Its contents
     * are measured within the window's width, so they cannot tell it they need more: they report
     * the width they want here, and the window controller (listening on the window's root view)
     * resizes the window. Main thread only.
     */
    @JvmStatic
    fun setContentWidthListener(root: View, listener: ((Int) -> Unit)?) {
        if (listener == null) widthListeners.remove(root) else widthListeners[root] = listener
    }

    @JvmStatic
    fun reportContentWidth(view: View, width: Int) {
        widthListeners[view.rootView]?.invoke(width)
    }

    /**
     * Middle of the status icons' button (the quick settings) on the screen, in pixels, or NaN
     * before it was laid out. Main thread only.
     */
    @JvmStatic
    var quickSettingsChipCenterPx = Float.NaN

    /** Middle of the bell (the notifications) on the screen, in pixels, or NaN. Main thread only. */
    @JvmStatic
    var notificationsChipCenterPx = Float.NaN

    /**
     * Middle of the button that opens a panel of the single bar, on the screen, or NaN while it was
     * not laid out. Like the bar's other popups, the panel opens above its button (#346): the
     * notifications above the bell with the separate panels ([isSeparate]), else above the status
     * icons, where one button opens the quick settings with the notifications stacked on them.
     */
    @JvmStatic
    fun findPanelAnchorPx(isNotificationsPanel: Boolean, isSeparate: Boolean): Float =
        if (isNotificationsPanel && isSeparate) notificationsChipCenterPx else quickSettingsChipCenterPx

    /**
     * Left edge, in pixels, of a panel [panelWidthPx] wide centered over [anchorPx]
     * ([findPanelAnchorPx]), or null while the button was not laid out. The panel keeps [paddingPx]
     * from the screen's edges. The notification stack, a legacy view, is placed with the same
     * number as its panel, so it never sits at another place than the panel.
     */
    @JvmStatic
    fun findPanelStartPx(anchorPx: Float, screenWidthPx: Int, panelWidthPx: Int, paddingPx: Int): Int? {
        if (anchorPx.isNaN()) return null
        val last = (screenWidthPx - panelWidthPx - paddingPx).coerceAtLeast(paddingPx)
        return (anchorPx - panelWidthPx / 2f).roundToInt().coerceIn(paddingPx, last)
    }

    /**
     * Height of the quick settings panel while it is open, in pixels, or 0. The single bar opens
     * the notifications above it, in the same column.
     */
    var quickSettingsPanelHeightPx by mutableFloatStateOf(0f)

    private val openPanelBounds = HashMap<OverlayKey, Rect>()

    private val isPcProcess by lazy { isPcDevice() }

    /**
     * The bounds the shade window takes touches in, given the new [bounds] of [panel] (null once
     * it closed): every open panel's. The shade window of a PC takes touches only within the
     * bounds reported (ShadeTouchableRegionManager), and the single bar opens the notifications
     * and the quick settings together: each report replaced the other panel's, so a click on that
     * panel went outside the window and closed both (#253). Anything but a PC keeps the panel's
     * own bounds. Main thread only.
     */
    @JvmStatic
    fun mergeShadePanelBounds(panel: OverlayKey, bounds: Rect?): Rect? {
        if (!isPcProcess) return bounds
        openPanelBounds.remove(panel)
        bounds?.let { openPanelBounds[panel] = Rect(it) }
        if (openPanelBounds.isEmpty()) return null
        return Rect().apply { openPanelBounds.values.forEach { union(it) } }
    }

    // Each display's taskbar hides on its own (#486): its status window follows that display's.
    private val taskbarHiddenListeners = HashMap<Int, MutableList<(Boolean) -> Unit>>()
    private val windowHiddenDisplays = HashSet<Int>()
    private val autoHiddenDisplays = HashSet<Int>()
    private val hiddenDisplays = HashSet<Int>()
    private var isKeyguardShowing = false

    /** Whether the taskbar of [displayId] is hidden: by the window manager, or by its auto hide. */
    @JvmStatic fun isTaskbarHidden(displayId: Int): Boolean = displayId in hiddenDisplays

    /**
     * The status bar window of the single bar sits on the taskbar's right end. Its own inset is
     * empty, so hiding the bars moves the taskbar away and left this window over the fullscreen app
     * (device #54): it follows the state reported here for its display
     * ([PcSingleBarTaskbarStartable], StatusBarWindowControllerImpl). Main thread only.
     */
    @JvmStatic
    fun addTaskbarHiddenListener(displayId: Int, listener: (Boolean) -> Unit) {
        taskbarHiddenListeners.getOrPut(displayId) { mutableListOf() } += listener
        // A display added while the keyguard shows starts hidden.
        publishTaskbarHidden(displayId)
        listener(isTaskbarHidden(displayId))
    }

    /**
     * Ends [addTaskbarHiddenListener]: the window of a removed display leaves the window manager,
     * and an update of its layout after that throws (#337). Main thread only.
     */
    @JvmStatic
    fun removeTaskbarHiddenListener(displayId: Int, listener: (Boolean) -> Unit) {
        taskbarHiddenListeners[displayId]?.remove(listener)
    }

    /** The window manager's state of the taskbar's window on [displayId]. */
    @JvmStatic
    fun reportTaskbarHidden(displayId: Int, hidden: Boolean) {
        windowHiddenDisplays.setContains(displayId, hidden)
        publishTaskbarHidden(displayId)
    }

    /** The auto hide of the bar of [displayId]: hidden until the pointer reaches the edge. */
    @JvmStatic
    fun reportAutoHidden(displayId: Int, hidden: Boolean) {
        autoHiddenDisplays.setContains(displayId, hidden)
        publishTaskbarHidden(displayId)
    }

    /**
     * The keyguard covers every display, and the taskbar's window stays shown under it: each
     * status window hides while it shows, or its buttons (notifications, quick settings, the
     * clipboard history) opened their panels on a locked device. Also with the bouncer up, and
     * while an app shows over the lock screen.
     */
    @JvmStatic
    fun reportKeyguardShowing(showing: Boolean) {
        if (showing == isKeyguardShowing) return
        isKeyguardShowing = showing
        (taskbarHiddenListeners.keys + hiddenDisplays).toList().forEach(::publishTaskbarHidden)
    }

    private fun publishTaskbarHidden(displayId: Int) {
        val hidden =
            isKeyguardShowing || displayId in windowHiddenDisplays || displayId in autoHiddenDisplays
        if (hidden == isTaskbarHidden(displayId)) return
        hiddenDisplays.setContains(displayId, hidden)
        taskbarHiddenListeners[displayId]?.toList()?.forEach { it(hidden) }
    }

    private fun MutableSet<Int>.setContains(displayId: Int, contains: Boolean) {
        if (contains) add(displayId) else remove(displayId)
    }

    /**
     * [bounds], measured in the window of [view], moved to the screen: the status bar window of
     * the single bar is not at the screen's top left corner.
     */
    fun toScreen(view: View, bounds: RectF): RectF {
        val origin = IntArray(2).also(view::getLocationOnScreen)
        return RectF(bounds).apply { offset(origin[0].toFloat(), origin[1].toFloat()) }
    }
}
