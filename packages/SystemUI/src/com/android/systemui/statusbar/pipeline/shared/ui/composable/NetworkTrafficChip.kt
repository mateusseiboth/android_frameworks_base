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

import android.content.Context
import android.content.ContentResolver
import android.content.ContextWrapper
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import lineageos.providers.LineageSettings
import org.lineageos.internal.statusbar.LineageStatusBarItem
import org.lineageos.internal.statusbar.NetworkTraffic

/**
 * LineageOS' network traffic monitor (Settings > Status bar > Network traffic monitor) in the
 * desktop status bar. It is LineageOS' own [NetworkTraffic] view, so the mode, units, auto-hide and
 * arrows settings and the rate calculation are the ones the phone status bar uses. The view takes
 * no space while the monitor is off, has no connection, or auto-hide holds it back.
 */
@Composable
fun NetworkTrafficChip(areaDark: IsAreaDark, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val padding = DesktopStatusBar.Dimensions.ElementSpacing / 2
    val paddingPx = with(LocalDensity.current) { padding.roundToPx() }
    // SystemUI runs as the headless system user, but the person's settings live in the current
    // user. The view reads its settings through its context's resolver, so hand it one for that user.
    // The bar is composed while the login screen's user is current, so follow user switches and
    // rebuild the view, with its observers, for the person who logs in.
    val (userId, _) = rememberCurrentUser(context)
    val host =
        remember(context, userId) { NetworkTrafficHost(CurrentUserContext(context, userId), paddingPx) }

    DisposableEffect(host) {
        val observer = host.observePosition()
        onDispose { host.unobservePosition(observer) }
    }

    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = areaDark::isDarkTheme,
        modifier = modifier.fillMaxHeight(),
    ) { tint ->
        key(host) {
            AndroidView(
                factory = { host },
                update = { it.setTint(tint.toArgb()) },
                modifier = Modifier.fillMaxHeight(),
            )
        }
    }
}

/** A context whose content resolver reads and observes the current user's settings. */
private class CurrentUserContext(base: Context, userId: Int) : ContextWrapper(base) {
    private val userResolver: ContentResolver =
        base.createContextAsUser(UserHandle.of(userId), 0).contentResolver

    override fun getContentResolver(): ContentResolver = userResolver

    override fun getApplicationContext(): Context = this
}

/**
 * Stands in for the phone status bar's item holder: [NetworkTraffic] only refreshes while a
 * [LineageStatusBarItem.Manager] above it says it is visible, and takes its text color from the
 * manager's dark receivers. The desktop bar is always visible, and Compose supplies the tint.
 */
private class NetworkTrafficHost(context: Context, paddingPx: Int) :
    FrameLayout(context), LineageStatusBarItem.Manager {
    private val darkReceivers = mutableListOf<LineageStatusBarItem.DarkReceiver>()
    private val visibilityReceivers = mutableListOf<LineageStatusBarItem.VisibilityReceiver>()
    private val traffic = NetworkTraffic(context)
    private var tint = Color.WHITE

    init {
        traffic.maxLines = 2
        traffic.gravity = Gravity.CENTER
        traffic.setPadding(paddingPx, 0, paddingPx, 0)
        // The phone bar has three slots (start, center, end) and shows the view in the one the
        // setting names. The desktop bar has one slot, so the view always takes the stored
        // position and the position preference changes nothing on a PC.
        traffic.setViewPosition(readPosition())
        addView(
            traffic,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
    }

    fun setTint(newTint: Int) {
        if (newTint == tint) return
        tint = newTint
        darkReceivers.forEach { it.onDarkChanged(ArrayList<Rect>(), 0f, tint) }
    }

    /** Follows the position setting, since the view only shows in the slot it names. */
    fun observePosition(): ContentObserver {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    traffic.setViewPosition(readPosition())
                    // The view re-reads its own settings on the same change, so give it a moment
                    // before asking it to evaluate the new position.
                    postDelayed({ refresh() }, REFRESH_DELAY_MS)
                }
            }
        context.contentResolver.registerContentObserver(
            LineageSettings.Secure.getUriFor(LineageSettings.Secure.NETWORK_TRAFFIC_POSITION),
            /* notifyForDescendants = */ false,
            observer,
            UserHandle.USER_ALL,
        )
        return observer
    }

    fun unobservePosition(observer: ContentObserver) {
        context.contentResolver.unregisterContentObserver(observer)
    }

    // NetworkTraffic has no method to re-evaluate its position. A visibility change makes it
    // update its view state, so flip it off and on.
    private fun refresh() {
        visibilityReceivers.forEach { it.onVisibilityChanged(false) }
        visibilityReceivers.forEach { it.onVisibilityChanged(true) }
    }

    private fun readPosition(): Int =
        LineageSettings.Secure.getInt(
            context.contentResolver,
            LineageSettings.Secure.NETWORK_TRAFFIC_POSITION,
            POSITION_CENTER,
        )

    override fun addDarkReceiver(darkReceiver: LineageStatusBarItem.DarkReceiver) {
        darkReceivers.add(darkReceiver)
        darkReceiver.onDarkChanged(ArrayList<Rect>(), 0f, tint)
    }

    override fun removeDarkReceiver(darkReceiver: LineageStatusBarItem.DarkReceiver) {
        darkReceivers.remove(darkReceiver)
    }

    override fun addVisibilityReceiver(
        visibilityReceiver: LineageStatusBarItem.VisibilityReceiver
    ) {
        visibilityReceivers.add(visibilityReceiver)
        visibilityReceiver.onVisibilityChanged(true)
    }

    override fun removeVisibilityReceiver(
        visibilityReceiver: LineageStatusBarItem.VisibilityReceiver
    ) {
        visibilityReceivers.remove(visibilityReceiver)
    }

    private companion object {
        const val POSITION_CENTER = 1
        const val REFRESH_DELAY_MS = 100L
    }
}
