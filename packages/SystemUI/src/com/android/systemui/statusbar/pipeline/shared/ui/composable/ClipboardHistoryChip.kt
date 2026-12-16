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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.graphics.RectF
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.view.Display
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.res.R
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.ShadeHighlightChip
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon

/** PcClipboard: the history of what the person copied, and its panel. */
private object ClipboardHistory {
    const val PACKAGE = "org.lineageos.pcclipboard"
    val SERVICE = ComponentName(PACKAGE, "$PACKAGE.ClipboardHistoryService")

    /** The service's one way call that opens or closes the panel (PcClipboard's PanelToggle). */
    const val DESCRIPTOR = "$PACKAGE.PanelToggle"
    const val TRANSACTION_TOGGLE = IBinder.FIRST_CALL_TRANSACTION

    /** The call's arguments (PcClipboard's PanelWindow.EXTRA_*). */
    const val EXTRA_DISPLAY_ID = "display_id"
    const val EXTRA_ANCHOR_RIGHT = "anchor_right"
    const val EXTRA_ANCHOR_BOTTOM = "anchor_bottom"
    const val EXTRA_ANCHOR_TOP = "anchor_top"
}

/**
 * Meta+V (KEY_GESTURE_TYPE_TOGGLE_CLIPBOARD_HISTORY): the clipboard button of the display with the
 * focus opens or closes its panel, as a click on it does. Main thread only.
 */
object ClipboardHistoryShortcut {
    private val buttons = mutableMapOf<Int, () -> Unit>()

    fun register(displayId: Int, toggle: () -> Unit) {
        buttons[displayId] = toggle
    }

    fun unregister(displayId: Int, toggle: () -> Unit) {
        if (buttons[displayId] === toggle) buttons.remove(displayId)
    }

    /** The button on [displayId], else the one on the default display. */
    fun toggle(displayId: Int) {
        (buttons[displayId] ?: buttons[Display.DEFAULT_DISPLAY])?.invoke()
    }
}

/**
 * The clipboard history button, left of the status icons. While it shows, the app's history service
 * runs bound in the person's user, so every copy is kept; a click opens the history panel on this
 * display. Hidden when the app is not there, and on the login screen (the headless system user).
 */
@Composable
fun ClipboardHistoryChip(areaDark: IsAreaDark, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = LocalView.current
    val (userId, unlocks) = rememberCurrentUser(context)
    if (!remember(userId, unlocks) { isHistoryAvailable(context, userId) }) return
    val isSingleBar = remember(context) { PcSingleBar.isEnabled(context) }
    val history = rememberHistoryService(context, userId)
    var chipBounds by remember { mutableStateOf(Rect.Zero) }
    val toggle by rememberUpdatedState {
        togglePanel(history.service, context.displayId, view.toScreen(chipBounds), isSingleBar)
    }
    DisposableEffect(context.displayId) {
        val displayId = context.displayId
        val onShortcut: () -> Unit = { toggle() }
        ClipboardHistoryShortcut.register(displayId, onShortcut)
        onDispose { ClipboardHistoryShortcut.unregister(displayId, onShortcut) }
    }

    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = areaDark::isDarkTheme,
    ) { tint ->
        val description = stringResource(R.string.accessibility_clipboard_history)
        ShadeHighlightChip(
            modifier =
                modifier
                    .height(DesktopStatusBar.Dimensions.ChipHeight)
                    .widthIn(min = DesktopStatusBar.Dimensions.ChipHeight)
                    .semantics { contentDescription = description }
                    .sysuiResTag("clipboardHistory"),
            onClick = toggle,
            // Like the notifications chip: the touch target fills the bar's height, so the icon
            // sits on the same line as the status icons, and the spacing to its neighbours is
            // split between their touch targets.
            clickTargetModifier =
                Modifier.fillMaxHeight()
                    .padding(horizontal = DesktopStatusBar.Dimensions.ElementSpacing / 2)
                    .onGloballyPositioned { chipBounds = it.boundsInWindow() },
            hoverBackgroundColor = tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_HOVER),
            rippleColor = tint.copy(alpha = ChipHighlightModel.Companion.Alpha.TRANSPARENT_RIPPLE),
            horizontalArrangement =
                Arrangement.spacedBy(
                    DesktopStatusBar.Dimensions.ChipInternalSpacing,
                    Alignment.CenterHorizontally,
                ),
            includePadding = false,
        ) {
            // The size of the Wi-Fi and Ethernet icons next to it, not the smaller default of
            // composable status bar icons.
            StatusBarIcon(
                icon = Icon.Resource(resId = R.drawable.ic_clipboard_history, contentDescription = null),
                tint = tint,
                iconHeightDp = dimensionResource(R.dimen.status_bar_wifi_signal_size),
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
    }
}

/**
 * The user on screen, updated when another one logs in, and a count of user unlocks. After a
 * restart the person's user is still locked when the bar is first drawn: the clipboard app is not
 * direct boot aware, so its service only resolves once the user is unlocked, and the button has to
 * look again then.
 */
@Composable
internal fun rememberCurrentUser(context: Context): Pair<Int, Int> {
    var userId by remember { mutableIntStateOf(ActivityManager.getCurrentUser()) }
    var unlocks by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    userId = ActivityManager.getCurrentUser()
                    if (intent.action == Intent.ACTION_USER_UNLOCKED) unlocks++
                }
            }
        val filter = IntentFilter(Intent.ACTION_USER_SWITCHED)
        filter.addAction(Intent.ACTION_USER_UNLOCKED)
        context.registerReceiverForAllUsers(receiver, filter, null, null, Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return userId to unlocks
}

private fun isHistoryAvailable(context: Context, userId: Int): Boolean {
    if (UserManager.isHeadlessSystemUserMode() && userId == UserHandle.USER_SYSTEM) return false
    val intent = Intent().setComponent(ClipboardHistory.SERVICE)
    return context.packageManager.resolveServiceAsUser(intent, 0, userId) != null
}

/** The binding that keeps the history service running, and the service it gives, once connected. */
private class HistoryConnection : ServiceConnection {
    var service: IBinder? = null
        private set

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        this.service = service
    }

    override fun onServiceDisconnected(name: ComponentName) {
        service = null
    }
}

/** Keeps the history service of [userId] bound, so every copy is kept, while the button shows. */
@Composable
private fun rememberHistoryService(context: Context, userId: Int): HistoryConnection {
    val connection = remember(context, userId) { HistoryConnection() }
    DisposableEffect(connection) {
        val isBound =
            context.bindServiceAsUser(
                Intent().setComponent(ClipboardHistory.SERVICE),
                connection,
                Context.BIND_AUTO_CREATE,
                UserHandle.of(userId),
            )
        onDispose { if (isBound) context.unbindService(connection) }
    }
    return connection
}

/** [bounds], measured in this view's window, on the screen: the single bar's window is not at its corner. */
private fun View.toScreen(bounds: Rect): Rect {
    if (bounds == Rect.Zero) return bounds
    val screen = PcSingleBar.toScreen(this, RectF(bounds.left, bounds.top, bounds.right, bounds.bottom))
    return Rect(screen.left, screen.top, screen.right, screen.bottom)
}

/**
 * The button's click: the history service opens the panel on this display, its right edge on the
 * button's, under the status bar or above the single bar at the bottom of the screen (#124), or closes
 * it when it shows. The panel places its own window from these values, in screen pixels.
 *
 * The panel is a window of PcClipboard's service, not an activity: starting an activity made its task
 * the focused one, and the window in front lost the focus and its title bar went inactive until the
 * panel closed, which the bar's other popups never do (#346). A one way call: SystemUI never waits
 * for the app.
 */
private fun togglePanel(service: IBinder?, displayId: Int, chipBounds: Rect, isSingleBar: Boolean) {
    service ?: return
    val args = Bundle()
    args.putInt(ClipboardHistory.EXTRA_DISPLAY_ID, displayId)
    if (chipBounds != Rect.Zero) {
        args.putInt(ClipboardHistory.EXTRA_ANCHOR_RIGHT, chipBounds.right.toInt())
        when {
            isSingleBar -> args.putInt(ClipboardHistory.EXTRA_ANCHOR_TOP, chipBounds.top.toInt())
            else -> args.putInt(ClipboardHistory.EXTRA_ANCHOR_BOTTOM, chipBounds.bottom.toInt())
        }
    }
    val data = Parcel.obtain()
    try {
        data.writeInterfaceToken(ClipboardHistory.DESCRIPTOR)
        data.writeBundle(args)
        service.transact(ClipboardHistory.TRANSACTION_TOGGLE, data, null, IBinder.FLAG_ONEWAY)
    } catch (e: RemoteException) {
        Log.w(TAG, "Clipboard history panel not toggled", e)
    } finally {
        data.recycle()
    }
}

private const val TAG = "ClipboardHistoryChip"
