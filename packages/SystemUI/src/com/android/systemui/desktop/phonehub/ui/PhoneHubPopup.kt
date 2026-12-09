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

package com.android.systemui.desktop.phonehub.ui

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.Composable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.DialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.util.Assert
import javax.inject.Inject

/** The taskbar's CapivaConnect button: what the panel opens next to. [bounds] are the screen's. */
data class PhoneHubAnchor(val display: Display, val bounds: Rect)

/**
 * The phone panel's window: a dialog above the taskbar's button, or under it if the button is in
 * the screen's upper half. A dialog, not the quick actions overlay, because the panel takes
 * text: the inline reply needs a window that can hold the keyboard's focus.
 */
@SysUISingleton
class PhoneHubPopup
@Inject
constructor(
    @Application private val context: Context,
    private val dialogFactory: SystemUIDialogFactory,
) {
    private var currentDialog: SystemUIDialog? = null
    private var dismissedAt = 0L

    val isShowing: Boolean
        get() = currentDialog?.isShowing == true

    /**
     * Opens the panel, or closes it when it shows. A click on the button while the panel shows
     * first reaches the panel as a touch outside, which closes it: that click must not open it
     * again.
     */
    fun toggle(anchor: PhoneHubAnchor, content: @Composable (dismiss: () -> Unit) -> Unit): Boolean {
        Assert.isMainThread()
        if (isShowing) {
            currentDialog?.dismiss()
            return false
        }
        if (SystemClock.uptimeMillis() - dismissedAt < REOPEN_GUARD_MS) return false
        show(anchor, content)
        return true
    }

    fun dismiss() {
        currentDialog?.dismiss()
    }

    private fun show(anchor: PhoneHubAnchor, content: @Composable (dismiss: () -> Unit) -> Unit) {
        val dialog =
            dialogFactory.create(
                context = context.createWindowContext(anchor.display, SystemUIDialog.DIALOG_WINDOW_TYPE, null),
                theme = R.style.Theme_SystemUI_Dialog_LinuxTray,
                refreshBackgroundOnThemeChange = false,
                dialogDelegate = Delegate(anchor),
            ) { dialog ->
                content(dialog::dismiss)
            }
        currentDialog = dialog
        dialog.show()
    }

    private inner class Delegate(private val anchor: PhoneHubAnchor) : DialogDelegate<SystemUIDialog> {

        override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
            dialog.setCanceledOnTouchOutside(true)
            val window = dialog.window ?: return
            window.clearFlags(LayoutParams.FLAG_DIM_BEHIND)
            // The reply field opens the keyboard over the panel, not the panel moved by it.
            window.setSoftInputMode(LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            window.attributes = window.attributes.apply { placeNextTo(anchor, dialog.context) }
            window.setHideOverlayWindows(true)
        }

        override fun onStop(dialog: SystemUIDialog) {
            if (currentDialog !== dialog) return
            currentDialog = null
            dismissedAt = SystemClock.uptimeMillis()
        }

        override fun getWidth(dialog: SystemUIDialog): Int = SystemUIDialog.calculateDialogWidthWithInsets(dialog, PANEL_WIDTH_DP)

        // It opens from the bar like the bar's other popups, which leave the taskbar in place.
        override fun shouldStashTaskbar(dialog: SystemUIDialog): Boolean = false
    }

    private fun LayoutParams.placeNextTo(anchor: PhoneHubAnchor, context: Context) {
        val windowManager = context.getSystemService(WindowManager::class.java) ?: return
        val screen = windowManager.maximumWindowMetrics.bounds
        val bounds = anchor.bounds
        val isAtBottom = bounds.centerY() > screen.centerY()
        val gap = (PANEL_GAP_DP * context.resources.displayMetrics.density).toInt()
        val width = (PANEL_WIDTH_DP * context.resources.displayMetrics.density).toInt()
        // Centered on the button, kept on the screen.
        val left = (bounds.centerX() - width / 2).coerceIn(gap, maxOf(gap, screen.right - width - gap))
        gravity = (if (isAtBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.LEFT
        x = left
        y = gap + if (isAtBottom) screen.bottom - bounds.top else bounds.bottom
        // x and y count from the screen's edges, the bars included.
        fitInsetsTypes = 0
        title = WINDOW_TITLE
    }

    private companion object {
        const val PANEL_WIDTH_DP = 400
        const val PANEL_GAP_DP = 6f
        const val REOPEN_GUARD_MS = 300L
        // Used for debugging only, not user visible.
        const val WINDOW_TITLE = "Phone panel"
    }
}
