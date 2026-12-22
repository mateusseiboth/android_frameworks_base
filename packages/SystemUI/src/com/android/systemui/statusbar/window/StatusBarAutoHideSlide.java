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

package com.android.systemui.statusbar.window;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * Slides the status half of the single bar over the screen's bottom edge, along with the auto
 * hidden taskbar it sits on, or the auto hidden top bar over the top edge. Launcher3's
 * TaskbarAutoHideSlide moves the taskbar with the same durations and curves: change them together.
 * Main thread only.
 *
 * It scrolls what the window's view draws and leaves the view and its window in their place, so
 * nothing asks the window manager for a layout while it moves.
 */
class StatusBarAutoHideSlide {
    private static final long SHOW_DURATION_MS = 220;
    private static final long HIDE_DURATION_MS = 180;

    private final View mView;
    private ValueAnimator mAnimator;

    StatusBarAutoHideSlide(View view) {
        mView = view;
    }

    /** Shows or hides the view: with a slide, from where the last one left it, or at once. */
    void setHidden(boolean hidden, boolean animate) {
        if (!animate || !mView.isLaidOut()) {
            reset();
            mView.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
            return;
        }
        int distance = mView.getHeight();
        if (hidden) {
            start(getOffset(), distance, () -> mView.setVisibility(View.INVISIBLE));
        } else {
            float from = mAnimator != null ? getOffset() : distance;
            start(from, 0, null);
            mView.setVisibility(View.VISIBLE);
        }
    }

    /** Slides the contents in from above the view, {@code height} being the bar's. */
    void showFromTop(int height) {
        start(mAnimator != null ? getOffset() : -height, 0, null);
    }

    /**
     * Slides the contents out above the view, then runs {@code onHidden}, unless another slide or
     * {@link #reset} came first. The view stays visible: an invisible window gets no pointer.
     */
    void hideToTop(int height, Runnable onHidden) {
        start(getOffset(), -height, onHidden);
    }

    /** Stops a slide and puts the contents in their place. */
    void reset() {
        stop();
        setOffset(0);
    }

    /** {@code onHidden} runs once the contents are out: null for a slide that shows them. */
    private void start(float from, float to, final Runnable onHidden) {
        final boolean isHiding = onHidden != null;
        stop();
        setOffset(from);
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        mAnimator = animator;
        animator.setDuration(isHiding ? HIDE_DURATION_MS : SHOW_DURATION_MS);
        // Fast at first on the way in, gathering speed on the way out.
        animator.setInterpolator(isHiding
                ? new PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
                : new PathInterpolator(0.05f, 0.7f, 0.1f, 1f));
        animator.addUpdateListener(a -> setOffset((float) a.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                // Not for a slide that stop() replaced: its end is not the bar's.
                if (mAnimator != animation) {
                    return;
                }
                mAnimator = null;
                if (isHiding) {
                    onHidden.run();
                }
            }
        });
        animator.start();
    }

    /** How far below their place the contents are drawn (above it when negative). */
    private float getOffset() {
        return -mView.getScrollY();
    }

    private void setOffset(float offset) {
        mView.setScrollY(-Math.round(offset));
    }

    private void stop() {
        ValueAnimator animator = mAnimator;
        mAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }
}
