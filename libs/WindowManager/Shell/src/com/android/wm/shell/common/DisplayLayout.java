/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.wm.shell.common;

import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.os.Process.SYSTEM_UID;
import static android.provider.Settings.Global.DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS;
import static android.view.Display.FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS;
import static android.view.Surface.ROTATION_180;

import static java.lang.Math.max;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Insets;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Size;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.DisplayInfo;
import android.view.InsetsState;
import android.view.Surface;
import android.view.WindowInsets;

import androidx.annotation.VisibleForTesting;

import com.android.internal.R;
import com.android.internal.policy.SystemBarUtils;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Contains information about the layout-properties of a display. This refers to internal layout
 * like insets/cutout/rotation. In general, this can be thought of as the shell analog to
 * DisplayPolicy.
 */
public class DisplayLayout {
    @IntDef(prefix = { "NAV_BAR_" }, value = {
            NAV_BAR_LEFT,
            NAV_BAR_RIGHT,
            NAV_BAR_BOTTOM,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface NavBarPosition {}

    // Navigation bar position values
    public static final int NAV_BAR_LEFT = 1 << 0;
    public static final int NAV_BAR_RIGHT = 1 << 1;
    public static final int NAV_BAR_BOTTOM = 1 << 2;

    private static final String TAG = "DisplayLayout";

    private int mUiMode;
    private int mWidth;
    private int mHeight;
    private RectF mGlobalBoundsDp;
    @Nullable
    private DisplayCutout mCutout;
    @Surface.Rotation
    private int mRotation;
    private int mDensityDpi;
    private final Rect mNonDecorInsets = new Rect();
    private final Rect mStableInsets = new Rect();
    private boolean mHasNavigationBar = false;
    private boolean mHasStatusBar = false;
    private int mNavBarFrameHeight = 0;
    private int mTaskbarFrameHeight = 0;
    // A PC's taskbar and top bar auto hide (Settings.Secure pc_taskbar_autohide and
    // pc_top_bar_autohide): only for a window that fills the screen, so only the maximize bounds
    // take their space.
    private boolean mPcTaskbarAutoHide = false;
    private boolean mPcTopBarAutoHide = false;
    // Height in dp of a PC's taskbar as the launcher lays it out (the bar and, when it floats, the
    // gap under it), or 0 to use the framework's taskbar height.
    private float mPcTaskbarHeightDp = 0;
    private int mCaptionBarHeight = 0;
    private boolean mAllowSeamlessRotationDespiteNavBarMoving = false;
    private boolean mNavigationBarCanMove = false;
    private boolean mReverseDefaultRotation = false;
    @VisibleForTesting
    InsetsState mInsetsState = new InsetsState();

    /**
     * Different from {@link #equals(Object)}, this method compares the basic geometry properties
     * of two {@link DisplayLayout} objects including width, height, rotation, density, cutout.
     *
     * @return {@code true} if the given {@link DisplayLayout} is identical geometry wise.
     */
    public boolean isSameGeometry(@NonNull DisplayLayout other) {
        return mWidth == other.mWidth
                && mHeight == other.mHeight
                && mRotation == other.mRotation
                && mDensityDpi == other.mDensityDpi
                && Objects.equals(mCutout, other.mCutout);
    }

    /**
     * @return {@code true} if the given {@link DisplayLayout} is identical geometry wise but
     * differs in its rotation.
     */
    public boolean isSameRotatedGeometry(@NonNull DisplayLayout other) {
        if (mRotation == other.mRotation || mDensityDpi != other.mDensityDpi) return false;
        DisplayCutout cutoutRotated = mCutout.getRotated(
                mWidth, mHeight, mRotation, other.mRotation);
        if (mRotation == ROTATION_180) {
            return mWidth == other.mWidth
                    && mHeight == other.mHeight
                    && Objects.equals(cutoutRotated, other.mCutout);
        } else {
            return mWidth == other.mHeight
                    && mHeight == other.mWidth
                    && Objects.equals(cutoutRotated, other.mCutout);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DisplayLayout)) return false;
        final DisplayLayout other = (DisplayLayout) o;
        return mUiMode == other.mUiMode
                && mWidth == other.mWidth
                && mHeight == other.mHeight
                && Objects.equals(mGlobalBoundsDp, other.mGlobalBoundsDp)
                && Objects.equals(mCutout, other.mCutout)
                && mRotation == other.mRotation
                && mDensityDpi == other.mDensityDpi
                && Objects.equals(mNonDecorInsets, other.mNonDecorInsets)
                && Objects.equals(mStableInsets, other.mStableInsets)
                && mHasNavigationBar == other.mHasNavigationBar
                && mHasStatusBar == other.mHasStatusBar
                && mAllowSeamlessRotationDespiteNavBarMoving
                        == other.mAllowSeamlessRotationDespiteNavBarMoving
                && mNavigationBarCanMove == other.mNavigationBarCanMove
                && mReverseDefaultRotation == other.mReverseDefaultRotation
                && mNavBarFrameHeight == other.mNavBarFrameHeight
                && mTaskbarFrameHeight == other.mTaskbarFrameHeight
                && mCaptionBarHeight == other.mCaptionBarHeight
                && Objects.equals(mInsetsState, other.mInsetsState);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mUiMode, mWidth, mHeight, mGlobalBoundsDp, mCutout, mRotation,
                mDensityDpi, mNonDecorInsets, mStableInsets, mHasNavigationBar, mHasStatusBar,
                mNavBarFrameHeight, mTaskbarFrameHeight, mAllowSeamlessRotationDespiteNavBarMoving,
                mNavigationBarCanMove, mReverseDefaultRotation, mInsetsState, mCaptionBarHeight);
    }

    /**
     * Create empty layout.
     */
    public DisplayLayout() {
    }

    /**
     * Construct a custom display layout using a DisplayInfo.
     * @param info
     * @param res
     */
    public DisplayLayout(DisplayInfo info, Resources res, boolean hasNavigationBar,
            boolean hasStatusBar) {
        init(info, res, hasNavigationBar, hasStatusBar);
    }

    /**
     * Construct a display layout based on a live display.
     * @param context Used for resources.
     * @param rawDisplay Display object for the layout
     * @param hasNavigationBar whether the navigation bar is visible on that display
     * @param hasStatusBar whether the status bar is visible on that display
     */
    public DisplayLayout(@NonNull Context context, @NonNull Display rawDisplay,
            boolean hasNavigationBar, boolean hasStatusBar) {
        DisplayInfo info = new DisplayInfo();
        rawDisplay.getDisplayInfo(info);
        // A PC's other displays carry the taskbar too (hasStatusBar is true for them): the single
        // bar reserves no top bar there either, and the maximize bounds stop above the taskbar's
        // own height, as on the built-in display (#283).
        mPcTaskbarAutoHide = isPcTaskbarAutoHide(context, rawDisplay);
        mPcTopBarAutoHide = isPcTopBarAutoHide(context);
        mPcTaskbarHeightDp = getPcTaskbarHeightDp(context, rawDisplay);
        init(info, context.getResources(), hasNavigationBar,
                hasStatusBar && !isPcSingleBar(context));
    }

    /**
     * Construct a display layout based on a live display.
     *
     * @param context Used for resources.
     */
    public DisplayLayout(@NonNull Context context, @NonNull Display rawDisplay) {
        final int displayId = rawDisplay.getDisplayId();
        DisplayInfo info = new DisplayInfo();
        rawDisplay.getDisplayInfo(info);
        mPcTaskbarAutoHide = isPcTaskbarAutoHide(context, rawDisplay);
        mPcTopBarAutoHide = isPcTopBarAutoHide(context);
        mPcTaskbarHeightDp = getPcTaskbarHeightDp(context, rawDisplay);
        init(info, context.getResources(), hasNavigationBar(info, context, displayId),
                hasStatusBar(displayId) && !isPcSingleBar(context));
    }

    /**
     * Auto hide of a PC's taskbar and of its top bar, each on its own (Settings.Secure, off when
     * unset): a hidden bar draws over the apps, so the desktop's maximize bounds must not leave its
     * height out. Both hide only for a window that fills the screen, so the others keep clear of
     * them ({@link #getMaximizeBounds}). SystemUI's PcBarSettings keeps the same names.
     * SystemUI, which hosts the shell, restarts when the top bar's changes; the taskbar's is
     * followed live ({@link #setPcTaskbarAutoHide}), since its hide button turns it on and off.
     */
    public static final String PC_TASKBAR_AUTO_HIDE = "pc_taskbar_autohide";
    private static final String PC_TOP_BAR_AUTO_HIDE = "pc_top_bar_autohide";

    /** Settings.Secure pc_taskbar_autohide of the current user for {@code display}. */
    public static boolean isPcTaskbarAutoHide(Context context, @Nullable Display display) {
        return readPcDisplaySetting(context, PC_TASKBAR_AUTO_HIDE, display, 0) != 0;
    }

    private static final String PC_TASKBAR_SIZE = "pc_taskbar_size";

    /**
     * The Settings.Secure name of the taskbar's option {@code name} for {@code display} (#486):
     * the auto hide and the size are each display's own. The built-in display keeps the plain name;
     * any other display adds its uniqueId, which stays the same across boots and plugs, unlike its
     * displayId. SystemUI's PcBarSettings, Launcher3's PcDisplaySettings and Settings'
     * PcTaskbarDisplays build the same names.
     */
    private static String pcDisplayKey(String name, @Nullable Display display) {
        if (display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY
                || display.getUniqueId() == null) {
            return name;
        }
        return name + "_" + display.getUniqueId().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9_]", "_");
    }

    /** The option {@code name} of {@code display}: its own value, else the plain one. */
    private static int readPcDisplaySetting(Context context, String name,
            @Nullable Display display, int def) {
        final ContentResolver resolver = context.getContentResolver();
        final String own = Settings.Secure.getStringForUser(resolver,
                pcDisplayKey(name, display), UserHandle.USER_CURRENT);
        if (own != null) {
            try {
                return Integer.parseInt(own);
            } catch (NumberFormatException e) {
                // Not a number: the plain value counts.
            }
        }
        return Settings.Secure.getIntForUser(resolver, name, def, UserHandle.USER_CURRENT);
    }

    /** Whether the Settings.Secure {@code key} is the taskbar's auto hide of some display. */
    public static boolean isPcTaskbarAutoHideKey(@Nullable String key) {
        return key != null && (key.equals(PC_TASKBAR_AUTO_HIDE)
                || key.startsWith(PC_TASKBAR_AUTO_HIDE + "_"));
    }

    /**
     * Follows a change of a PC taskbar's auto hide: the desktop's maximize bounds leave the
     * taskbar's height out again, or stop leaving it out, without a new layout (#298).
     */
    public void setPcTaskbarAutoHide(Resources res, boolean autoHide) {
        if (mPcTaskbarAutoHide == autoHide) {
            return;
        }
        mPcTaskbarAutoHide = autoHide;
        recalcInsets(res);
    }

    private static boolean isPcTopBarAutoHide(Context context) {
        return readPcSetting(context, PC_TOP_BAR_AUTO_HIDE);
    }

    /**
     * The height of a PC's taskbar in dp, as Launcher3's PcBarMode has it for the layout in use
     * (Settings.Secure pc_single_bar, pc_classic_bar, pc_bar_dock): 50 for the classic layout, 52
     * for the two bars, 56 and a 6 dp gap for the floating ones. The maximize bounds of the
     * desktop stop above it. The bar grows with the taskbar's size (Settings.Secure
     * pc_taskbar_size: 1.25x, 1.5x), the gap does not. SystemUI, which hosts the shell, restarts
     * when one of them changes.
     */
    // Settings.Secure pc_taskbar_size to the factor, as SystemUI's PcBarSettings has it.
    private static final android.util.SparseArray<Float> PC_TASKBAR_SCALES = pcTaskbarScales();

    private static android.util.SparseArray<Float> pcTaskbarScales() {
        android.util.SparseArray<Float> scales = new android.util.SparseArray<>();
        scales.put(0, 1f);
        scales.put(1, 1.25f);
        scales.put(2, 1.5f);
        return scales;
    }

    private static float getPcTaskbarHeightDp(Context context, @Nullable Display display) {
        // Each display has its own size (#486).
        float scale = PC_TASKBAR_SCALES.get(
                readPcDisplaySetting(context, PC_TASKBAR_SIZE, display, 0), 1f);
        boolean single = readPcSetting(context, "pc_single_bar");
        if (single && readPcSetting(context, "pc_classic_bar")) {
            return 50 * scale;
        }
        if (!single && !readPcSetting(context, "pc_bar_dock")) {
            return 52 * scale;
        }
        // The floating bar keeps a 6 dp gap (pc_bar_floating, on when unset). With pc_bar_attach_
        // maximized the maximized windows stop above the bar alone: the bar sits on the edge for them.
        boolean floating = Settings.Secure.getIntForUser(context.getContentResolver(),
                "pc_bar_floating", 1, UserHandle.USER_CURRENT) != 0;
        boolean attaches = readPcSetting(context, "pc_bar_attach_maximized");
        return 56 * scale + (floating && !attaches ? 6 : 0);
    }

    private static boolean readPcSetting(Context context, String name) {
        return Settings.Secure.getIntForUser(context.getContentResolver(), name, 0,
                UserHandle.USER_CURRENT) != 0;
    }

    /**
     * A PC's single bar (Settings.Secure pc_single_bar) puts the status bar on the taskbar: nothing
     * is reserved at the top of the display, or desktop windows would stop below an empty strip.
     * SystemUI, which hosts the shell, restarts when the setting changes.
     */
    private static boolean isPcSingleBar(Context context) {
        return Settings.Secure.getIntForUser(context.getContentResolver(), "pc_single_bar", 0,
                UserHandle.USER_CURRENT) != 0;
    }

    public DisplayLayout(DisplayLayout dl) {
        set(dl);
    }

    /** sets this DisplayLayout to a copy of another on. */
    public void set(DisplayLayout dl) {
        mUiMode = dl.mUiMode;
        mWidth = dl.mWidth;
        mHeight = dl.mHeight;
        mGlobalBoundsDp = dl.mGlobalBoundsDp;
        mCutout = dl.mCutout;
        mRotation = dl.mRotation;
        mDensityDpi = dl.mDensityDpi;
        mHasNavigationBar = dl.mHasNavigationBar;
        mHasStatusBar = dl.mHasStatusBar;
        mAllowSeamlessRotationDespiteNavBarMoving = dl.mAllowSeamlessRotationDespiteNavBarMoving;
        mNavigationBarCanMove = dl.mNavigationBarCanMove;
        mReverseDefaultRotation = dl.mReverseDefaultRotation;
        mNavBarFrameHeight = dl.mNavBarFrameHeight;
        mTaskbarFrameHeight = dl.mTaskbarFrameHeight;
        mPcTaskbarAutoHide = dl.mPcTaskbarAutoHide;
        mPcTopBarAutoHide = dl.mPcTopBarAutoHide;
        mPcTaskbarHeightDp = dl.mPcTaskbarHeightDp;
        mCaptionBarHeight = dl.mCaptionBarHeight;
        mNonDecorInsets.set(dl.mNonDecorInsets);
        mStableInsets.set(dl.mStableInsets);
        mInsetsState.set(dl.mInsetsState, true /* copySources */);
    }

    private void init(DisplayInfo info, Resources res, boolean hasNavigationBar,
            boolean hasStatusBar) {
        mUiMode = res.getConfiguration().uiMode;
        mWidth = info.logicalWidth;
        mHeight = info.logicalHeight;
        mRotation = info.rotation;
        mCutout = info.displayCutout;
        mDensityDpi = info.logicalDensityDpi;
        mGlobalBoundsDp = new RectF();
        mHasNavigationBar = hasNavigationBar;
        mHasStatusBar = hasStatusBar;
        mAllowSeamlessRotationDespiteNavBarMoving = res.getBoolean(
            R.bool.config_allowSeamlessRotationDespiteNavBarMoving);
        mNavigationBarCanMove = res.getBoolean(R.bool.config_navBarCanMove);
        mReverseDefaultRotation = res.getBoolean(R.bool.config_reverseDefaultRotation);
        recalcInsets(res);
    }

    /**
     * Updates the current insets.
     */
    public void setInsets(Resources res, InsetsState state) {
        mInsetsState = state;
        recalcInsets(res);
    }

    @VisibleForTesting
    void recalcInsets(Resources res) {
        Rect cutoutInsets = mCutout == null ? null : mCutout.getSafeInsets();
        computeNonDecorInsets(mInsetsState, mNonDecorInsets, mHasNavigationBar, cutoutInsets);
        mStableInsets.set(mNonDecorInsets);
        if (mHasStatusBar) {
            convertNonDecorInsetsToStableInsets(res, mStableInsets, mCutout, mHasStatusBar);
        }
        mNavBarFrameHeight = getNavigationBarFrameHeight(res, mWidth, mHeight, mRotation,
                mInsetsState);
        mTaskbarFrameHeight = mPcTaskbarHeightDp > 0
                ? Math.round(mPcTaskbarHeightDp * res.getDisplayMetrics().density)
                : SystemBarUtils.getTaskbarHeight(res);
        if (mPcTaskbarAutoHide && mHasNavigationBar) {
            // It reports no inset, but stays shown over any window that does not fill the screen.
            mStableInsets.bottom = Math.max(mStableInsets.bottom, mTaskbarFrameHeight);
        }
        mCaptionBarHeight = res.getDimensionPixelSize(
                SystemBarUtils.getDesktopViewAppHeaderHeightId());
    }

    /**
     * Apply a rotation to this layout and its parameters.
     */
    public void rotateTo(Resources res, @Surface.Rotation int toRotation) {
        final int origWidth = mWidth;
        final int origHeight = mHeight;
        final int fromRotation = mRotation;
        final int rotationDelta = (toRotation - fromRotation + 4) % 4;
        final boolean changeOrient = (rotationDelta % 2) != 0;

        mRotation = toRotation;
        if (changeOrient) {
            mWidth = origHeight;
            mHeight = origWidth;
        }

        if (mCutout != null) {
            mCutout = mCutout.getRotated(origWidth, origHeight, fromRotation, toRotation);
        }

        recalcInsets(res);
    }

    /**
     * Update the dimensions of this layout.
     */
    public void resizeTo(Resources res, Size displaySize) {
        mWidth = displaySize.getWidth();
        mHeight = displaySize.getHeight();

        recalcInsets(res);
    }

    /**
     * Apply a rotation to this layout followed up by an update to its dimensions in new rotation.
     */
    public void rotateAndResizeTo(Resources res, @Surface.Rotation int toRotation,
            @NonNull Size displaySize) {
        // The convention is that if attempting to rotate and resize in one go, the new size should
        // be in the final rotation; so rotate the layout in place first.
        rotateTo(res, toRotation);
        resizeTo(res, displaySize);
    }

    /** Update the global bounds of this layout, in DP. */
    public void setGlobalBoundsDp(RectF bounds) {
        mGlobalBoundsDp = bounds;
    }

    /** Get this layout's non-decor insets. */
    public Rect nonDecorInsets() {
        return mNonDecorInsets;
    }

    /** Get this layout's stable insets. */
    public Rect stableInsets() {
        return mStableInsets;
    }

    /** Get this layout's caption bar height. */
    public int captionBarHeight() {
        return mCaptionBarHeight;
    }

    /** Get this layout's width in pixels. */
    public int width() {
        return mWidth;
    }

    /** Get this layout's height in pixels. */
    public int height() {
        return mHeight;
    }

    /** Get this layout's global bounds in the multi-display coordinate system in DP. */
    public RectF globalBoundsDp() {
        return mGlobalBoundsDp;
    }

    /** Get this layout's display rotation. */
    @Surface.Rotation
    public int rotation() {
        return mRotation;
    }

    /** Get this layout's display density. */
    public int densityDpi() {
        return mDensityDpi;
    }

    /** Get the density scale for the display. */
    public float density() {
        return mDensityDpi * DisplayMetrics.DENSITY_DEFAULT_SCALE;
    }

    /** Get whether this layout is landscape. */
    public boolean isLandscape() {
        return mWidth > mHeight;
    }

    /** Get the navbar frame (or window) height (used by ime). */
    public int navBarFrameHeight() {
        return mNavBarFrameHeight;
    }

    /** @return whether we can seamlessly rotate even if nav-bar can change sides. */
    public boolean allowSeamlessRotationDespiteNavBarMoving() {
        return mAllowSeamlessRotationDespiteNavBarMoving;
    }

    /**
     * Returns {@code true} if the navigation bar will change sides during rotation and the display
     * is not square.
     */
    public boolean navigationBarCanMove() {
        return mNavigationBarCanMove && mWidth != mHeight;
    }

    /** @return the rotation that would make the physical display "upside down". */
    public int getUpsideDownRotation() {
        boolean displayHardwareIsLandscape = mWidth > mHeight;
        if ((mRotation % 2) != 0) {
            displayHardwareIsLandscape = !displayHardwareIsLandscape;
        }
        if (displayHardwareIsLandscape) {
            return mReverseDefaultRotation ? Surface.ROTATION_270 : Surface.ROTATION_90;
        }
        return ROTATION_180;
    }

    /** Gets the orientation of this layout */
    public int getOrientation() {
        return (mWidth > mHeight) ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT;
    }

    /** Gets the calculated stable-bounds for this layout */
    public void getStableBounds(Rect outBounds) {
        outBounds.set(0, 0, mWidth, mHeight);
        outBounds.inset(mStableInsets);
    }

    /**
     * Gets the bounds of a maximized window: the stable bounds, and the space of a PC's bars that
     * auto hide, since they hide for such a window. Any other window, a snapped one too, has the
     * bars shown beside it and stays in the stable bounds.
     */
    public void getMaximizeBounds(Rect outBounds) {
        getStableBounds(outBounds);
        if (mPcTopBarAutoHide) {
            outBounds.top = mNonDecorInsets.top;
        }
        if (mPcTaskbarAutoHide) {
            outBounds.bottom = mHeight - mNonDecorInsets.bottom;
        }
    }

    /** Predicts the calculated stable bounds when in Desktop Mode. */
    public void getStableBoundsForDesktopMode(Rect outBounds) {
        getStableBounds(outBounds);

        if (mNavBarFrameHeight != mTaskbarFrameHeight) {
            // Currently not in pinned taskbar mode, exclude taskbar insets instead of current
            // navigation insets from bounds.
            outBounds.bottom = mHeight - mTaskbarFrameHeight;
        }
    }

    /** @return {@link DisplayCutout} instance. */
    @Nullable
    public DisplayCutout getDisplayCutout() {
        return mCutout;
    }

    /**
     * Calculates the stable insets if we already have the non-decor insets.
     */
    private void convertNonDecorInsetsToStableInsets(Resources res, Rect inOutInsets,
            DisplayCutout cutout, boolean hasStatusBar) {
        if (!hasStatusBar) {
            return;
        }
        int statusBarHeight = SystemBarUtils.getStatusBarHeight(res, cutout);
        inOutInsets.top = max(inOutInsets.top, statusBarHeight);
    }

    /**
     * Calculates the insets for the areas that could never be removed in Honeycomb, i.e. system
     * bar or button bar.
     *
     * @param outInsets        the insets to return
     * @param hasNavigationBar indicates whether a navigation bar exists on the display
     */
    static void computeNonDecorInsets(InsetsState insetsState,
            Rect outInsets, boolean hasNavigationBar, @Nullable Rect cutout) {
        // don't look at the source cutout inset because it may not have been updated yet if we just
        // rotated. instead we have to rely on the manually rotated cutout and merge that into the
        // final insets
        final int types = (hasNavigationBar ? WindowInsets.Type.navigationBars() : 0);
        final Rect displayFrame = insetsState.getDisplayFrame();
        final Insets insets = insetsState.calculateInsets(
                displayFrame,
                displayFrame,
                types,
                true /* ignoreVisibility */);
        outInsets.set(insets.toRect());
        if (cutout != null) {
            mergeInsets(outInsets, cutout);
        }
    }

    private static void mergeInsets(Rect inOut, Rect other) {
        inOut.left = Math.max(inOut.left, other.left);
        inOut.top = Math.max(inOut.top, other.top);
        inOut.right = Math.max(inOut.right, other.right);
        inOut.bottom = Math.max(inOut.bottom, other.bottom);
    }

    static boolean hasNavigationBar(DisplayInfo info, Context context, int displayId) {
        if (displayId == Display.DEFAULT_DISPLAY) {
            // Allow a system property to override this. Used by the emulator.
            final String navBarOverride = SystemProperties.get("qemu.hw.mainkeys");
            if ("1".equals(navBarOverride)) {
                return false;
            } else if ("0".equals(navBarOverride)) {
                return true;
            }
            return context.getResources().getBoolean(R.bool.config_showNavigationBar);
        } else {
            boolean isUntrustedVirtualDisplay = info.type == Display.TYPE_VIRTUAL
                    && info.ownerUid != SYSTEM_UID;
            final ContentResolver resolver = context.getContentResolver();
            boolean forceDesktopOnExternal = Settings.Global.getInt(resolver,
                    DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS, 0) != 0;

            return ((info.flags & FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS) != 0
                    || (forceDesktopOnExternal && !isUntrustedVirtualDisplay));
            // TODO(b/142569966): make sure VR2D and DisplayWindowSettings are moved here somehow.
        }
    }

    static boolean hasStatusBar(int displayId) {
        return displayId == Display.DEFAULT_DISPLAY;
    }

    /** Retrieve navigation bar position from resources based on rotation and size. */
    public static @NavBarPosition int navigationBarPosition(Resources res, int displayWidth,
            int displayHeight, int rotation) {
        boolean navBarCanMove = displayWidth != displayHeight && res.getBoolean(
                com.android.internal.R.bool.config_navBarCanMove);
        if (navBarCanMove && displayWidth > displayHeight) {
            if (rotation == Surface.ROTATION_90) {
                return NAV_BAR_RIGHT;
            } else {
                return NAV_BAR_LEFT;
            }
        }
        return NAV_BAR_BOTTOM;
    }

    /** @see com.android.server.wm.DisplayPolicy#getNavigationBarFrameHeight */
    public int getNavigationBarFrameHeight(Resources res, int displayWidth,
            int displayHeight, int rotation, InsetsState insetsState) {
        int navBarPosition = navigationBarPosition(res, displayWidth, displayHeight, rotation);
        Rect displayFrame = insetsState.getDisplayFrame();
        final Insets insets = insetsState.calculateInsets(
                displayFrame,
                displayFrame,
                WindowInsets.Type.navigationBars(),
                true /* ignoreVisibility */);
        return switch (navBarPosition) {
            case NAV_BAR_LEFT -> insets.left;
            case NAV_BAR_RIGHT -> insets.right;
            default -> insets.bottom;
        };
    }

    /**
     * Converts a pixel value to a density-independent pixel (dp) value.
     *
     * @param px The pixel value to convert.
     * @return The equivalent value in DP units.
     */
    public float pxToDp(Number px) {
        return px.floatValue() * DisplayMetrics.DENSITY_DEFAULT / mDensityDpi;
    }

    /**
     * Converts a density-independent pixel (dp) value to a pixel value.
     *
     * @param dp The DP value to convert.
     * @return The equivalent value in pixel units.
     */
    public float dpToPx(Number dp) {
        return dp.floatValue() * mDensityDpi / DisplayMetrics.DENSITY_DEFAULT;
    }

    /**
     * Converts local pixel coordinates on this layout to global DP coordinates.
     *
     * @param xPx The x-coordinate in pixels, relative to the layout's origin.
     * @param yPx The y-coordinate in pixels, relative to the layout's origin.
     * @return A PointF object representing the coordinates in global DP units.
     */
    public PointF localPxToGlobalDp(Number xPx, Number yPx) {
        return new PointF(mGlobalBoundsDp.left + pxToDp(xPx),
                mGlobalBoundsDp.top + pxToDp(yPx));
    }

    /**
     * Converts global DP coordinates to local pixel coordinates on this layout.
     *
     * @param xDp The x-coordinate in global DP units.
     * @param yDp The y-coordinate in global DP units.
     * @return A PointF object representing the coordinates in local pixel units on this layout.
     */
    public PointF globalDpToLocalPx(Number xDp, Number yDp) {
        return new PointF(dpToPx(xDp.floatValue() - mGlobalBoundsDp.left),
                dpToPx(yDp.floatValue() - mGlobalBoundsDp.top));
    }
}
