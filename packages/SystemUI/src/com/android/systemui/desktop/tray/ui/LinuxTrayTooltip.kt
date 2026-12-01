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

package com.android.systemui.desktop.tray.ui

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog

/**
 * The name of a tray icon while the mouse rests on it, in a window of its own: the status bar's is
 * only as tall as the bar. Main thread only.
 */
internal class LinuxTrayTooltip(private val context: Context) {
    private var shown: View? = null
    private var shownBy: WindowManager? = null

    fun show(anchor: LinuxTrayAnchor, text: String) {
        hide()
        val windowContext =
            ContextThemeWrapper(
                context.createWindowContext(anchor.display, SystemUIDialog.DIALOG_WINDOW_TYPE, null),
                R.style.Theme_SystemUI,
            )
        val windowManager = windowContext.getSystemService(WindowManager::class.java) ?: return
        val view =
            LayoutInflater.from(windowContext)
                .inflate(com.android.internal.R.layout.tooltip, null)
        view.requireViewById<TextView>(android.R.id.message).text = text
        val params = buildParams(view, anchor.bounds, windowManager.maximumWindowMetrics.bounds)
        try {
            windowManager.addView(view, params)
        } catch (e: WindowManager.InvalidDisplayException) {
            Log.w("LinuxTray", "the display went away before its tooltip")
            return
        }
        shown = view
        shownBy = windowManager
    }

    fun hide() {
        shown?.let { shownBy?.removeViewImmediate(it) }
        shown = null
        shownBy = null
    }

    private fun buildParams(view: View, anchor: Rect, screen: Rect): LayoutParams {
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(unspecified, unspecified)
        val isAtBottom = anchor.centerY() > screen.centerY()
        val maxX = maxOf(0, screen.right - view.measuredWidth)
        return LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                SystemUIDialog.DIALOG_WINDOW_TYPE,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                gravity = (if (isAtBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.LEFT
                x = (anchor.centerX() - view.measuredWidth / 2).coerceIn(0, maxX)
                y = if (isAtBottom) screen.bottom - anchor.top else anchor.bottom
                fitInsetsTypes = 0
                windowAnimations = com.android.internal.R.style.Animation_Tooltip
                // Used for debugging only, not user visible.
                title = "Linux tray tooltip"
            }
    }
}
