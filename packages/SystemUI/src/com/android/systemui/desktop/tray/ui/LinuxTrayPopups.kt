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
import android.graphics.Rect
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.DialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.util.Assert
import javax.inject.Inject

/** A tray icon on the screen: what its popup opens next to. [bounds] are the screen's. */
data class LinuxTrayAnchor(val display: Display, val bounds: Rect)

/**
 * The popups of the tray icons, one at a time: under the icon, or above it when the bar is at the
 * bottom of the screen (the single bar).
 */
@SysUISingleton
class LinuxTrayPopups
@Inject
constructor(
    @Application private val context: Context,
    private val dialogFactory: SystemUIDialogFactory,
) {
    private var currentDialog: SystemUIDialog? = null

    /** [content] gets what closes the popup. */
    fun show(anchor: LinuxTrayAnchor, content: @Composable (dismiss: () -> Unit) -> Unit) {
        Assert.isMainThread()
        currentDialog?.dismiss()
        val dialog =
            dialogFactory.create(
                context =
                    context.createWindowContext(
                        anchor.display,
                        SystemUIDialog.DIALOG_WINDOW_TYPE,
                        null,
                    ),
                theme = R.style.Theme_SystemUI_Dialog_LinuxTray,
                refreshBackgroundOnThemeChange = false,
                dialogDelegate = Delegate(anchor),
            ) { dialog ->
                PopupSurface { content(dialog::dismiss) }
            }
        currentDialog = dialog
        dialog.show()
    }

    private inner class Delegate(private val anchor: LinuxTrayAnchor) :
        DialogDelegate<SystemUIDialog> {

        override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
            dialog.setCanceledOnTouchOutside(true)
            val window = dialog.window ?: return
            window.clearFlags(LayoutParams.FLAG_DIM_BEHIND)
            window.attributes = window.attributes.apply { placeNextTo(anchor, dialog.context) }
            window.setHideOverlayWindows(true)
        }

        override fun onStop(dialog: SystemUIDialog) {
            if (currentDialog === dialog) currentDialog = null
        }

        override fun getWidth(dialog: SystemUIDialog): Int =
            SystemUIDialog.calculateDialogWidthWithInsets(dialog, POPUP_WIDTH_DP)

        // It opens from the bar like the bar's other popups, which leave the taskbar in place.
        override fun shouldStashTaskbar(dialog: SystemUIDialog): Boolean = false
    }

    private fun LayoutParams.placeNextTo(anchor: LinuxTrayAnchor, context: Context) {
        val windowManager = context.getSystemService(WindowManager::class.java) ?: return
        val screen = windowManager.maximumWindowMetrics.bounds
        val bounds = anchor.bounds
        val isAtBottom = bounds.centerY() > screen.centerY()
        val isAtRight = bounds.centerX() > screen.centerX()
        val gap = (POPUP_GAP_DP * context.resources.displayMetrics.density).toInt()
        gravity =
            (if (isAtBottom) Gravity.BOTTOM else Gravity.TOP) or
                (if (isAtRight) Gravity.RIGHT else Gravity.LEFT)
        x = maxOf(gap, if (isAtRight) screen.right - bounds.right else bounds.left)
        y = gap + if (isAtBottom) screen.bottom - bounds.top else bounds.bottom
        // x and y count from the screen's edges, the bars included.
        fitInsetsTypes = 0
        title = WINDOW_TITLE
    }

    @Composable
    private fun PopupSurface(content: @Composable () -> Unit) {
        val maxHeight = LocalConfiguration.current.screenHeightDp.dp * MAX_SCREEN_FRACTION
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
        ) {
            Column(
                modifier =
                    Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)
            ) {
                content()
            }
        }
    }

    private companion object {
        const val POPUP_WIDTH_DP = 280
        const val POPUP_GAP_DP = 4f
        const val MAX_SCREEN_FRACTION = 0.7f
        // Used for debugging only, not user visible.
        const val WINDOW_TITLE = "Linux tray"
    }
}
