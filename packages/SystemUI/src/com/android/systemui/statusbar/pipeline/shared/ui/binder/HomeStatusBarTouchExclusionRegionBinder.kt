/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.shared.ui.binder

import android.graphics.Rect
import android.graphics.Region
import com.android.systemui.common.ui.view.onLayoutChanged
import com.android.systemui.desktop.PcSingleBar
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.lifecycle.setSnapshotBinding
import com.android.systemui.statusbar.layout.ui.viewmodel.AppHandlesViewModel
import com.android.systemui.statusbar.phone.PhoneStatusBarView
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.awaitCancellation

/** Binds a [PhoneStatusBarView] to [AppHandlesViewModel]'s touch exclusion region. */
object HomeStatusBarTouchExclusionRegionBinder {

    /**
     * Reports the updated touchable region to the [PhoneStatusBarView] calculated from the touch
     * exclusion region provided.
     */
    fun bind(view: PhoneStatusBarView, appHandlesViewModel: AppHandlesViewModel): DisposableHandle {
        // Update touchable regions when touchableExclusionRegion changes
        view.repeatWhenAttached {
            view.setSnapshotBinding {
                updateTouchableRegion(view, appHandlesViewModel.touchableExclusionRegion)
            }
            // The single bar's window changes width with its contents while this view may keep its
            // size: the region follows the window's root.
            val root = view.rootView
            val rootListener =
                android.view.View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                    if (l != oldL || t != oldT || r != oldR || b != oldB) {
                        // After the layout pass, with the window's final size.
                        view.post {
                            updateTouchableRegion(view, appHandlesViewModel.touchableExclusionRegion)
                        }
                    }
                }
            if (PcSingleBar.isEnabled(view.context)) root.addOnLayoutChangeListener(rootListener)
            try {
                awaitCancellation()
            } finally {
                root.removeOnLayoutChangeListener(rootListener)
            }
        }

        // Update touchable region when status bar bounds change
        return view.onLayoutChanged {
            _,
            left,
            top,
            right,
            bottom,
            oldLeft,
            oldTop,
            oldRight,
            oldBottom ->
            if (top == oldTop && left == oldLeft && right == oldRight && bottom == oldBottom) {
                return@onLayoutChanged
            }
            updateTouchableRegion(view, appHandlesViewModel.touchableExclusionRegion)
        }
    }

    private fun updateTouchableRegion(view: PhoneStatusBarView, touchableExclusionRegion: Region) {
        // A layout can come before the view is in its window, or after it left: nothing to update then
        // (the attach runs this again).
        if (!view.isAttachedToWindow || view.viewRootImpl == null) return
        val touchableRegion = calculateTouchableRegion(view, touchableExclusionRegion)
        view.updateTouchableRegion(touchableRegion)
        touchableRegion.recycle()
    }

    private fun calculateTouchableRegion(
        view: PhoneStatusBarView,
        touchExclusionRegion: Region,
    ): Region {
        val outBounds = Rect()
        view.getBoundsOnScreen(outBounds)
        // The single bar's window is the bar itself: all of it takes touches, and no more.
        if (PcSingleBar.isEnabled(view.context)) {
            view.rootView.getBoundsOnScreen(outBounds)
        }
        val touchableRegion =
            Region.obtain().apply {
                set(outBounds)
                op(touchExclusionRegion, Region.Op.DIFFERENCE)
            }
        // The bounds and the exclusions are on the screen, and ViewRootImpl.setTouchableRegion takes
        // the window's coordinates: the same once the window is at the screen's corner (the bar at the
        // top), not for the single bar's window at the bottom right.
        val origin = IntArray(2).also(view.rootView::getLocationOnScreen)
        touchableRegion.translate(-origin[0], -origin[1])
        if (PcSingleBar.isEnabled(view.context)) {
            touchableRegion.op(0, 0, view.rootView.width, view.rootView.height, Region.Op.INTERSECT)
        }
        return touchableRegion
    }
}
