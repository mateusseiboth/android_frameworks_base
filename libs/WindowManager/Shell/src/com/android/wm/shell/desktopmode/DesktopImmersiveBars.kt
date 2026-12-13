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
package com.android.wm.shell.desktopmode

import android.os.Binder
import android.view.WindowInsets.Type.navigationBars
import android.view.WindowInsets.Type.statusBars
import android.window.WindowContainerTransaction
import com.android.wm.shell.RootDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer

/**
 * Hides the status bar and the taskbar of a display while a window that the person took to full
 * screen keeps its bars (#315, reverses the #240 rule that left the desk for it). An app that asks
 * to hide its bars hides them itself, so this only covers the window whose app does not.
 */
class DesktopImmersiveBars(
    private val taskOrganizer: ShellTaskOrganizer,
    private val rootDisplayAreaOrganizer: RootDisplayAreaOrganizer,
) {
    private val owner = Binder()
    private val displaysHidden = mutableSetOf<Int>()

    /** The displays whose bars this hides now. */
    val hiddenDisplays: Set<Int>
        get() = displaysHidden.toSet()

    /** Hides the bars of [displayId] when [shouldHide], shows them again when not. */
    fun update(displayId: Int, shouldHide: Boolean) {
        if ((displayId in displaysHidden) == shouldHide) return
        val displayToken = rootDisplayAreaOrganizer.getDisplayTokenForDisplay(displayId) ?: return
        val hidingTypes = if (shouldHide) statusBars() or navigationBars() else 0
        val wct =
            WindowContainerTransaction().apply {
                setSystemBarVisibilityOverride(displayToken, owner, 0, hidingTypes)
            }
        taskOrganizer.applyTransaction(wct)
        if (shouldHide) displaysHidden.add(displayId) else displaysHidden.remove(displayId)
    }
}
