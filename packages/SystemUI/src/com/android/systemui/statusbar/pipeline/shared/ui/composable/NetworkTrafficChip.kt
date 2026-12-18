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

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import kotlin.math.ceil
import kotlin.math.max
import lineageos.providers.LineageSettings
import org.lineageos.internal.statusbar.LineageStatusBarItem
import org.lineageos.internal.statusbar.NetworkTraffic

/**
 * LineageOS' network traffic monitor (Settings > Status bar > Network traffic monitor) in the
 * desktop status bar. It is LineageOS' own [NetworkTraffic] view, so the mode, units, auto-hide and
 * arrows settings and the rate calculation are the ones the phone status bar uses. The view takes
 * no space while the monitor is off, has no connection, or auto-hide holds it back.
 *
 * The text has the clock's font and is sized like the date under the clock, in sp of the bar's
 * density, so it follows the font size and the taskbar size as the clock does (#410).
 */
@Composable
fun NetworkTrafficChip(areaDark: IsAreaDark, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val padding = DesktopStatusBar.Dimensions.ElementSpacing / 2
    val paddingPx = with(LocalDensity.current) { padding.roundToPx() }
    val textStyle = rememberTrafficTextStyle()
    // SystemUI runs as the headless system user, but the person's settings live in the current
    // user. The view reads its settings through its context's resolver, so hand it one for that
    // user. The bar is composed while the login screen's user is current, so follow user switches
    // and rebuild the view, with its observers, for the person who logs in.
    val (userId, _) = rememberCurrentUser(context)
    val host =
        remember(context, userId) {
            NetworkTrafficHost(CurrentUserContext(context, userId), paddingPx)
        }

    DisposableEffect(host) {
        val observer = host.observeSettings()
        onDispose { host.unobserveSettings(observer) }
    }

    WithAdaptiveTint(
        highlightModel = ChipHighlightModel.Transparent,
        isDarkProvider = areaDark::isDarkTheme,
        modifier = modifier.fillMaxHeight(),
    ) { tint ->
        key(host) {
            AndroidView(
                factory = { host },
                update = {
                    it.setTint(tint.toArgb())
                    it.setTextStyle(textStyle)
                },
                // A layer of its own: a new rate records the chip again, not the whole bar (#351).
                modifier = Modifier.fillMaxHeight().graphicsLayer {},
            )
        }
    }
}

/** Text sizes in pixels and the typeface of the traffic, for one line or two (up and down). */
private data class TrafficTextStyle(
    val oneLineSizePx: Float,
    val oneLineHeightPx: Int,
    val twoLineSizePx: Float,
    val twoLineHeightPx: Int,
    val typeface: Typeface?,
)

/**
 * The clock's font family (labelLarge, as in DesktopStatusBar's TwoLineClock) converted with the
 * bar's density: in the single bar that density includes the taskbar size, and sp includes the font
 * size. Two lines take the date's size; one line is a step larger.
 */
@Composable
private fun rememberTrafficTextStyle(): TrafficTextStyle {
    val density = LocalDensity.current
    val fontFamily = MaterialTheme.typography.labelLarge.fontFamily
    val resolver = LocalFontFamilyResolver.current
    val typefaceState =
        remember(fontFamily, resolver) {
            resolver.resolve(
                fontFamily = fontFamily,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Normal,
                fontSynthesis = FontSynthesis.All,
            )
        }
    val typeface = typefaceState.value as? Typeface
    return remember(density, typeface) {
        with(density) {
            TrafficTextStyle(
                oneLineSizePx = 12.sp.toPx(),
                oneLineHeightPx = 16.sp.roundToPx(),
                twoLineSizePx = 11.sp.toPx(),
                twoLineHeightPx = 13.sp.roundToPx(),
                typeface = typeface,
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
 * [NetworkTraffic] made cheap to redraw on the desktop bar (#351) and readable on it (#410).
 *
 * The status window of the single bar is as wide as its contents, and its width goes to the taskbar
 * (PcSingleBar.reportContentWidth, PcBarSettings.STATUS_WIDTH_PX): a rate one digit longer resized
 * the window, wrote a setting, relaid out the launcher's full screen, blurred taskbar and moved the
 * window again. So the view keeps a slot as wide as the widest rate it showed, with room for at
 * least [MIN_DIGITS] digits, and its digits have one width: a new rate then only redraws the view.
 * The slot is measured again when the style or a traffic setting changes.
 *
 * NetworkTraffic sets its own text size, from dimensions in the platform's resources (8sp for two
 * lines) read once, which ignore the taskbar size. Those calls are ignored here: the size comes
 * from [setTextStyle].
 */
private class DesktopNetworkTraffic(context: Context) : NetworkTraffic(context) {
    // TextView's constructor sets the text before this class's fields are set.
    private var isReady = false
    private var style: TrafficTextStyle? = null
    private var isTwoLines = false
    private var digitWidthPx = 0f
    private var slotWidthPx = 0
    private val hideRunnable = Runnable { hideRate() }

    init {
        includeFontPadding = false
        fontFeatureSettings = "tnum"
        isReady = true
    }

    fun setTextStyle(newStyle: TrafficTextStyle) {
        if (newStyle == style) return
        style = newStyle
        applyStyle()
        clearSlot()
    }

    /** Measures the slot again for the text shown, after a setting changed its units or arrows. */
    fun clearSlot() {
        slotWidthPx = 0
        val current = text
        if (current.isNullOrEmpty()) {
            setMinWidth(0)
            setMaxWidth(Int.MAX_VALUE)
            return
        }
        reserveSlot(current)
    }

    override fun setTextSize(unit: Int, size: Float) {
        // NetworkTraffic's own sizes: see the class comment.
    }

    override fun setText(text: CharSequence?, type: TextView.BufferType?) {
        if (!isReady || text.isNullOrEmpty()) {
            super.setText(text, type)
            return
        }
        val hasTwoLines = text.indexOf('\n') >= 0
        if (hasTwoLines != isTwoLines) {
            // The mode changed between one line and two: a new size, and a slot for it alone.
            isTwoLines = hasTwoLines
            slotWidthPx = 0
            applyStyle()
        }
        reserveSlot(text)
        super.setText(text, type)
    }

    /**
     * With auto-hide on, the rate hides a few seconds after it drops below the threshold, not on
     * the first quiet sample: a rate around the threshold would otherwise add and remove the slot,
     * and resize the bar, every two seconds.
     */
    override fun setVisibility(newVisibility: Int) {
        if (!isReady) {
            super.setVisibility(newVisibility)
            return
        }
        removeCallbacks(hideRunnable)
        if (newVisibility == View.GONE && visibility == View.VISIBLE && isAutoHideOn()) {
            postDelayed(hideRunnable, HIDE_DELAY_MS)
            return
        }
        super.setVisibility(newVisibility)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideRunnable)
        super.onDetachedFromWindow()
    }

    private fun hideRate() {
        super.setVisibility(View.GONE)
    }

    private fun isAutoHideOn(): Boolean {
        val resolver = context.contentResolver
        val mode =
            LineageSettings.Secure.getInt(resolver, LineageSettings.Secure.NETWORK_TRAFFIC_MODE, 0)
        val autoHide =
            LineageSettings.Secure.getInt(
                resolver,
                LineageSettings.Secure.NETWORK_TRAFFIC_AUTOHIDE,
                0,
            )
        return mode != 0 && autoHide == 1
    }

    private fun applyStyle() {
        val current = style ?: return
        typeface = current.typeface
        super.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            if (isTwoLines) current.twoLineSizePx else current.oneLineSizePx,
        )
        setLineHeight(if (isTwoLines) current.twoLineHeightPx else current.oneLineHeightPx)
        digitWidthPx = paint.measureText(DIGIT)
    }

    /**
     * Widens the slot when [text] needs more room. Called before the text is set: with a fixed
     * width and the same number of lines, TextView swaps the text in and only invalidates itself.
     */
    private fun reserveSlot(text: CharSequence) {
        val width =
            ceil(measureWidestLine(text)).toInt() + compoundPaddingLeft + compoundPaddingRight
        if (width <= slotWidthPx) return
        slotWidthPx = width
        setMinWidth(width)
        setMaxWidth(width)
    }

    private fun measureWidestLine(text: CharSequence): Float {
        var widest = 0f
        var start = 0
        while (start < text.length) {
            var end = text.indexOf('\n', start)
            if (end < 0) end = text.length
            widest = max(widest, measureLine(text, start, end))
            start = end + 1
        }
        return widest
    }

    // The line as if it had at least MIN_DIGITS digits; with tabular digits all take one width.
    private fun measureLine(text: CharSequence, start: Int, end: Int): Float {
        var digits = 0
        for (i in start until end) {
            if (text[i].isDigit()) digits++
        }
        val missing = (MIN_DIGITS - digits).coerceAtLeast(0)
        return paint.measureText(text, start, end) + missing * digitWidthPx
    }

    private companion object {
        const val MIN_DIGITS = 3
        const val DIGIT = "0"
        const val HIDE_DELAY_MS = 5000L
    }
}

/**
 * Stands in for the phone status bar's item holder: [NetworkTraffic] only refreshes while a
 * [LineageStatusBarItem.Manager] above it says it is visible, and takes its text color from the
 * manager's dark receivers. Compose supplies the tint. The traffic is visible to it only while the
 * bar is on screen: not with the screen off, and not while the taskbar, and this window with it, is
 * hidden (#351). Without that the rate was sampled and drawn every two seconds all the time.
 */
private class NetworkTrafficHost(context: Context, paddingPx: Int) :
    FrameLayout(context), LineageStatusBarItem.Manager {
    private val darkReceivers = mutableListOf<LineageStatusBarItem.DarkReceiver>()
    private val visibilityReceivers = mutableListOf<LineageStatusBarItem.VisibilityReceiver>()
    private val traffic = DesktopNetworkTraffic(context)
    private val settleRunnable = Runnable { settle() }
    private var tint = Color.WHITE
    private var isAttached = false
    private var isScreenOn = true
    private var isActive = false

    init {
        traffic.maxLines = 2
        // The rate keeps its end next to the arrows while the slot is wider than the text.
        traffic.gravity = Gravity.CENTER_VERTICAL or Gravity.END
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

    fun setTextStyle(style: TrafficTextStyle) {
        traffic.setTextStyle(style)
    }

    /**
     * Follows the position setting, since the view only shows in the slot it names, and measures
     * the slot again when the mode, units or arrows change its width.
     */
    fun observeSettings(): ContentObserver {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    traffic.setViewPosition(readPosition())
                    // The view re-reads its own settings on the same change, so give it a moment
                    // before asking it to evaluate the new position and measuring it.
                    removeCallbacks(settleRunnable)
                    postDelayed(settleRunnable, REFRESH_DELAY_MS)
                }
            }
        OBSERVED_SETTINGS.forEach {
            context.contentResolver.registerContentObserver(
                LineageSettings.Secure.getUriFor(it),
                /* notifyForDescendants = */ false,
                observer,
                UserHandle.USER_ALL,
            )
        }
        return observer
    }

    fun unobserveSettings(observer: ContentObserver) {
        context.contentResolver.unregisterContentObserver(observer)
        removeCallbacks(settleRunnable)
    }

    private fun settle() {
        traffic.clearSlot()
        refresh()
    }

    // NetworkTraffic has no method to re-evaluate its position. A visibility change makes it
    // update its view state, so flip it off and back.
    private fun refresh() {
        visibilityReceivers.forEach { it.onVisibilityChanged(false) }
        visibilityReceivers.forEach { it.onVisibilityChanged(isActive) }
    }

    override fun onAttachedToWindow() {
        // Runs before the traffic view attaches and registers its receiver, which then gets the
        // state at once (addVisibilityReceiver).
        isAttached = true
        isScreenOn = display?.state != Display.STATE_OFF
        super.onAttachedToWindow()
        updateActive()
    }

    override fun onDetachedFromWindow() {
        isAttached = false
        removeCallbacks(settleRunnable)
        updateActive()
        super.onDetachedFromWindow()
    }

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        isScreenOn = screenState == View.SCREEN_STATE_ON
        updateActive()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateActive()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateActive()
    }

    private fun updateActive() {
        val active = isAttached && isScreenOn && windowVisibility == View.VISIBLE && isShown
        if (active == isActive) return
        isActive = active
        visibilityReceivers.forEach { it.onVisibilityChanged(active) }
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
        visibilityReceiver.onVisibilityChanged(isActive)
    }

    override fun removeVisibilityReceiver(
        visibilityReceiver: LineageStatusBarItem.VisibilityReceiver
    ) {
        visibilityReceivers.remove(visibilityReceiver)
    }

    private companion object {
        const val POSITION_CENTER = 1
        const val REFRESH_DELAY_MS = 100L
        val OBSERVED_SETTINGS =
            listOf(
                LineageSettings.Secure.NETWORK_TRAFFIC_POSITION,
                LineageSettings.Secure.NETWORK_TRAFFIC_MODE,
                LineageSettings.Secure.NETWORK_TRAFFIC_UNITS,
                LineageSettings.Secure.NETWORK_TRAFFIC_SHOW_UNITS,
                LineageSettings.Secure.NETWORK_TRAFFIC_HIDE_ARROWS,
            )
    }
}
