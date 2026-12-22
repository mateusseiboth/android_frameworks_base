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

package com.android.systemui.statusbar.window;

import static android.view.WindowInsets.Type.mandatorySystemGestures;
import static android.view.WindowInsets.Type.statusBars;
import static android.view.WindowInsets.Type.tappableElement;
import static android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
import static android.view.WindowManager.LayoutParams.PRIVATE_FLAG_COLOR_SPACE_AGNOSTIC;

import static com.android.systemui.util.leak.RotationUtils.ROTATION_LANDSCAPE;
import static com.android.systemui.util.leak.RotationUtils.ROTATION_NONE;
import static com.android.systemui.util.leak.RotationUtils.ROTATION_SEASCAPE;
import static com.android.systemui.util.leak.RotationUtils.ROTATION_UPSIDE_DOWN;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Binder;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.IWindowManager;
import android.view.InsetsFrameProvider;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;

import androidx.annotation.NonNull;

import com.android.internal.policy.SystemBarUtils;
import com.android.systemui.animation.ActivityTransitionAnimator;
import com.android.systemui.animation.DelegateTransitionAnimatorController;
import com.android.systemui.log.LogBuffer;
import com.android.systemui.log.MultiDisplayStatusBarLogger;
import com.android.systemui.log.core.LogLevel;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.data.repository.StatusBarConfigurationController;
import com.android.systemui.desktop.PcBarSettings;
import com.android.systemui.desktop.PcSingleBar;
import com.android.systemui.statusbar.layout.StatusBarContentInsetsProvider;
import com.android.systemui.statusbar.policy.ConfigurationController;
import com.android.systemui.statusbar.window.StatusBarWindowModule.InternalWindowViewInflater;
import com.android.systemui.unfold.UnfoldTransitionProgressProvider;
import com.android.systemui.unfold.util.JankMonitorTransitionProgressListener;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Encapsulates all logic for the status bar window state management.
 */
public class StatusBarWindowControllerImpl implements StatusBarWindowController {
    private static final String TAG = "StatusBarWindowController";
    private static final boolean DEBUG = false;
    // Auto hide: height of the strip that stays at the screen edge, and how long a shown bar stays.
    private static final float EDGE_DP = 4f;
    private static final long HIDE_DELAY_MS = 700;
    private static final long TOUCH_HIDE_DELAY_MS = 3000;

    private final Context mContext;
    private final WindowManager mWindowManager;
    private final StatusBarConfigurationController mStatusBarConfigurationController;
    private final IWindowManager mIWindowManager;
    private final StatusBarContentInsetsProvider mContentInsetsProvider;
    private final LogBuffer mLogBuffer;
    private final MultiDisplayStatusBarLogger mMultiDisplayLogger;
    private final int mDisplayId;
    private int mBarHeight = -1;
    private final State mCurrentState = new State();
    private boolean mIsAttached;

    private final StatusBarWindowView mStatusBarWindowView;
    // The container in which we should run launch animations started from the status bar and
    //   expanding into the opening window.
    private final ViewGroup mLaunchAnimationContainer;
    private WindowManager.LayoutParams mLp;
    private final WindowManager.LayoutParams mLpChanged;
    private final Binder mInsetsSourceOwner = new Binder();
    // The single bar layout of a PC: this window is the status bar's contents at the bottom right
    // end of the taskbar, and takes no top inset.
    private final boolean mIsSingleBar;
    // The single bar's width in pixels, measured from its contents (0 until the first layout).
    private int mContentWidth;
    // Where this window ends, counted from the screen's right edge: in the classic layout where the
    // taskbar's 3 buttons begin, in the dock where its status area ends, else the floating bar's
    // inset and padding.
    private int mNavWidthPx;
    // The floating single bar and its dock sit this far above the screen's bottom edge.
    private int mBottomGapPx;
    // The floating bar's largest gap, and how far it floats now: 1 floating, 0 on the edge.
    private int mMaxGapPx;
    private float mFloatProgress = 1f;
    private android.animation.ValueAnimator mFloatAnimator;
    // Whether the taskbar, which this window sits on in the single bar, is hidden.
    private boolean mTaskbarHidden;
    // Slides this half of the single bar along with the taskbar, for the auto hide only: the
    // keyguard and a fullscreen app hide it at once.
    private final StatusBarAutoHideSlide mAutoHideSlide;
    private boolean mIsAutoHideChange;
    // Auto hide of the top bar (Settings.Secure pc_top_bar_autohide), only in the two bars layout,
    // where this window is the top bar: while a window fills the screen it is a thin strip at the
    // screen's top edge until the pointer reaches it. It provides no inset either way.
    private final boolean mIsTopBarAutoHide;
    private boolean mTopRevealed;
    // Where the last slide goes, while mTopRevealed waits for its end to take the height away.
    private boolean mIsTopShown;
    private boolean mIsScreenFilled;
    private boolean mIsPointerOnTop;
    private final int mEdgeHeight;
    private final android.os.Handler mHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable mHideTop = () -> setTopShown(false);
    private final Runnable mReportStatusExit = this::reportStatusExit;
    // Undoes what the window follows on a PC (the taskbar, the bar's settings) while attached.
    private final List<Runnable> mUnfollow = new ArrayList<>();

    private final ConfigurationController.ConfigurationListener mConfigurationListener =
            new ConfigurationController.ConfigurationListener() {
                @Override
                public void onConfigChanged(Configuration newConfig) {
                    refreshStatusBarHeight();
                }
            };

    @AssistedInject
    public StatusBarWindowControllerImpl(
            @Assisted Context context,
            @InternalWindowViewInflater StatusBarWindowViewInflater statusBarWindowViewInflater,
            @Assisted WindowManager windowManager,
            @Assisted StatusBarConfigurationController statusBarConfigurationController,
            IWindowManager iWindowManager,
            @Assisted StatusBarContentInsetsProvider contentInsetsProvider,
            Optional<UnfoldTransitionProgressProvider> unfoldTransitionProgressProvider,
            @StatusBarWindowLog LogBuffer logBuffer,
            @Assisted int displayId,
            MultiDisplayStatusBarLogger multiDisplayLogger) {
        mContext = context;
        mIsSingleBar = PcSingleBar.isEnabled(context);
        mIsTopBarAutoHide = PcBarSettings.isTopBarAutoHide(context);
        mEdgeHeight = Math.max(2, Math.round(
                EDGE_DP * context.getResources().getDisplayMetrics().density));
        mDisplayId = displayId;
        mWindowManager = windowManager;
        mStatusBarConfigurationController = statusBarConfigurationController;
        mIWindowManager = iWindowManager;
        mContentInsetsProvider = contentInsetsProvider;
        mLogBuffer = logBuffer;
        mMultiDisplayLogger = multiDisplayLogger;
        mStatusBarWindowView = statusBarWindowViewInflater.inflate(context);
        mAutoHideSlide = new StatusBarAutoHideSlide(mStatusBarWindowView);
        mLaunchAnimationContainer = mStatusBarWindowView.findViewById(
                R.id.status_bar_launch_animation_container);
        mLpChanged = new WindowManager.LayoutParams();
        fitSingleBarToContent();

        if (mBarHeight < 0) {
            mBarHeight = getConfiguredBarHeight();
        }
        unfoldTransitionProgressProvider.ifPresent(
                unfoldProgressProvider -> unfoldProgressProvider.addCallback(
                        new JankMonitorTransitionProgressListener(
                                /* attachedViewProvider=*/ () -> mStatusBarWindowView)));
    }

    @Override
    public int getStatusBarHeight() {
        // The single bar has no bar at the top.
        return mIsSingleBar ? 0 : mBarHeight;
    }

    @Override
    public void refreshStatusBarHeight() {
        Trace.beginSection("StatusBarWindowController#refreshStatusBarHeight");
        try {
            int heightFromConfig = getConfiguredBarHeight();

            if (mBarHeight != heightFromConfig) {
                mBarHeight = heightFromConfig;
                apply(mCurrentState);
            }

            if (DEBUG) Log.v(TAG, "defineSlots");
        } finally {
            Trace.endSection();
        }
    }

    @Override
    public void attach() {
        mStatusBarWindowView.setStatusBarConfigurationController(mStatusBarConfigurationController);
        // Before the layout params: they take the bar's position from what this reads.
        followBar();
        // Now that the status bar window encompasses the sliding panel and its
        // translucent backdrop, the entire thing is made TRANSLUCENT and is
        // hardware-accelerated.
        Trace.beginSection("StatusBarWindowController.getBarLayoutParams");
        mLp = getBarLayoutParams(mContext.getDisplay().getRotation());
        Trace.endSection();

        boolean added = false;
        try {
            mWindowManager.addView(mStatusBarWindowView, mLp);
            added = true;
            mMultiDisplayLogger.logStatusBarWindowAdded(mDisplayId);
        } catch (WindowManager.InvalidDisplayException e) {
            mMultiDisplayLogger.logStatusBarWindowAddFailure(mDisplayId);
            // Wrapping this in a try/catch to avoid crashes when a display is instantly removed
            // after being added, and initialization hasn't finished yet.
            Log.e(
                    TAG,
                    "Unable to add view to WindowManager. Display with id "
                            + mContext.getDisplayId()
                            + " doesn't exist anymore.",
                    e);
        }
        mStatusBarConfigurationController.addCallback(mConfigurationListener);
        refreshStatusBarHeight();
        mLpChanged.copyFrom(mLp);

        mContentInsetsProvider.addCallback(this::calculateStatusBarLocationsForAllRotations);
        calculateStatusBarLocationsForAllRotations();
        // A window the display refused is not in the window manager: nothing may update it.
        mIsAttached = added;
        apply(mCurrentState);
    }

    /**
     * The store stops the controller of a removed display from a background thread, while the
     * bar's listeners update the window from the main thread (#337): the window leaves on the main
     * thread, so no update runs between the attached check and the removal, nor after it.
     */
    @Override
    public void stop() {
        mHandler.post(this::removeWindow);
    }

    private void removeWindow() {
        mIsAttached = false;
        unfollowBar();
        try {
            mWindowManager.removeView(mStatusBarWindowView);
            mMultiDisplayLogger.logStatusBarWindowRemoved(mDisplayId);
        } catch (IllegalArgumentException e) {
            mMultiDisplayLogger.logStatusBarWindowRemoveFailure(mDisplayId);
            // Wrapping this in a try/catch to avoid crashes when a display is instantly removed
            // after being added, and initialization hasn't finished yet.
            // When that happens, adding the View to WindowManager fails, and therefore removing
            // it here will fail too, since it wasn't added in the first place.
            Log.e(TAG, "Failed to remove View from WindowManager. View was not attached", e);
        }
        mStatusBarConfigurationController.removeCallback(mConfigurationListener);
    }

    @Override
    public void addViewToWindow(@NonNull View view, @NonNull ViewGroup.LayoutParams layoutParams) {
        mStatusBarWindowView.addView(view, layoutParams);
    }

    @NonNull
    @Override
    public View getBackgroundView() {
        return mStatusBarWindowView.findViewById(R.id.status_bar_container);
    }

    @NonNull
    @Override
    public Optional<ActivityTransitionAnimator.Controller> wrapAnimationControllerIfInStatusBar(
            @NonNull View rootView,
            @NonNull ActivityTransitionAnimator.Controller animationController) {
        if (rootView != mStatusBarWindowView) {
            return Optional.empty();
        }

        animationController.setTransitionContainer(mLaunchAnimationContainer);
        return Optional.of(
                new DelegateTransitionAnimatorController(animationController) {
                    @Override
                    public void onTransitionAnimationStart(boolean isExpandingFullyAbove) {
                        getDelegate().onTransitionAnimationStart(isExpandingFullyAbove);
                        setLaunchAnimationRunning(
                                true, /* source= */ animationController.toString());
                    }

                    @Override
                    public void onTransitionAnimationEnd(boolean isExpandingFullyAbove) {
                        getDelegate().onTransitionAnimationEnd(isExpandingFullyAbove);
                        setLaunchAnimationRunning(
                                false, /* source= */ animationController.toString());
                    }
                });
    }

    private WindowManager.LayoutParams getBarLayoutParams(int rotation) {
        WindowManager.LayoutParams lp = getBarLayoutParamsForRotation(rotation);
        lp.paramsForRotation = new WindowManager.LayoutParams[4];
        for (int rot = Surface.ROTATION_0; rot <= Surface.ROTATION_270; rot++) {
            lp.paramsForRotation[rot] = getBarLayoutParamsForRotation(rot);
        }
        return lp;
    }

    private WindowManager.LayoutParams getBarLayoutParamsForRotation(int rotation) {
        int height = getConfiguredBarHeightForRotation(rotation);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                mIsSingleBar
                        ? WindowManager.LayoutParams.WRAP_CONTENT
                        : WindowManager.LayoutParams.MATCH_PARENT,
                visibleHeight(height),
                // The single bar sits on the taskbar, a navigation bar window: a status bar window
                // is in a lower layer, behind it, and the taskbar would take its touches.
                mIsSingleBar
                        ? WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL
                        : WindowManager.LayoutParams.TYPE_STATUS_BAR,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                PixelFormat.TRANSLUCENT);
        lp.privateFlags |= PRIVATE_FLAG_COLOR_SPACE_AGNOSTIC;
        lp.token = new Binder();
        lp.gravity = mIsSingleBar ? Gravity.BOTTOM | Gravity.END : Gravity.TOP;
        lp.x = mNavWidthPx;
        lp.y = mBottomGapPx;
        lp.setFitInsetsTypes(0 /* types */);
        String titleSuffix =
                mDisplayId == Display.DEFAULT_DISPLAY ? "" : "(displayId=" + mDisplayId + ")";
        lp.setTitle("StatusBar" + titleSuffix);
        lp.packageName = mContext.getPackageName();
        lp.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        final InsetsFrameProvider gestureInsetsProvider =
                new InsetsFrameProvider(mInsetsSourceOwner, 0, mandatorySystemGestures());
        final int safeTouchRegionHeight = mContext.getResources().getDimensionPixelSize(
                com.android.internal.R.dimen.display_cutout_touchable_region_size);
        if (safeTouchRegionHeight > 0) {
            gestureInsetsProvider.setMinimalInsetsSizeInDisplayCutoutSafe(
                    Insets.of(0, safeTouchRegionHeight, 0, 0));
        }
        if (mIsSingleBar || mIsTopBarAutoHide) {
            // No status bar inset, not even an empty one: whoever controls it would hide this
            // window's surface with it, and an empty inset has no animation to show it again. The
            // window hides with the taskbar instead (PcSingleBarTaskbarStartable).
            lp.providedInsets = new InsetsFrameProvider[] {
                    new InsetsFrameProvider(mInsetsSourceOwner, 0, tappableElement())
                            .setInsetsSize(getInsets(height))
            };
            return lp;
        }
        lp.providedInsets = new InsetsFrameProvider[] {
                new InsetsFrameProvider(mInsetsSourceOwner, 0, statusBars())
                        .setInsetsSize(getInsets(height)),
                new InsetsFrameProvider(mInsetsSourceOwner, 0, tappableElement())
                        .setInsetsSize(getInsets(height)),
                gestureInsetsProvider
        };
        return lp;

    }

    private void calculateStatusBarLocationsForAllRotations() {
        Rect[] bounds = new Rect[4];
        final DisplayCutout displayCutout = mContext.getDisplay().getCutout();
        bounds[0] = mContentInsetsProvider
                .getBoundingRectForPrivacyChipForRotation(ROTATION_NONE, displayCutout);
        bounds[1] = mContentInsetsProvider
                .getBoundingRectForPrivacyChipForRotation(ROTATION_LANDSCAPE, displayCutout);
        bounds[2] = mContentInsetsProvider
                .getBoundingRectForPrivacyChipForRotation(ROTATION_UPSIDE_DOWN, displayCutout);
        bounds[3] = mContentInsetsProvider
                .getBoundingRectForPrivacyChipForRotation(ROTATION_SEASCAPE, displayCutout);

        try {
            mIWindowManager.updateStaticPrivacyIndicatorBounds(mContext.getDisplayId(), bounds);
        } catch (RemoteException e) {
             //Swallow
        }
    }

    @Override
    public void setForceStatusBarVisible(boolean forceStatusBarVisible, String source) {
        mLogBuffer.log(
                /* tag= */ source,
                LogLevel.DEBUG,
                msg -> {
                    msg.setBool1(forceStatusBarVisible);
                    return kotlin.Unit.INSTANCE;
                },
                msg -> "ForcedVisible set to " + msg.getBool1()
        );
        mCurrentState.mForceStatusBarVisible = forceStatusBarVisible;
        apply(mCurrentState);
    }

    @Override
    public void setOngoingProcessRequiresStatusBarVisible(boolean visible, String source) {
        mLogBuffer.log(
                /* tag= */ source,
                LogLevel.DEBUG,
                msg -> {
                    msg.setBool1(visible);
                    return kotlin.Unit.INSTANCE;
                },
                msg -> "OngoingProcessRequiresVisible set to " + msg.getBool1()
        );
        mCurrentState.mOngoingProcessRequiresStatusBarVisible = visible;
        apply(mCurrentState);
    }

    /**
     * Set whether a launch animation is currently running. If true, this will ensure that the
     * window matches its parent height so that the animation is not clipped by the normal status
     * bar height.
     */
    private void setLaunchAnimationRunning(boolean isLaunchAnimationRunning, String source) {
        if (isLaunchAnimationRunning == mCurrentState.mIsLaunchAnimationRunning) {
            return;
        }

        mLogBuffer.log(
                /* tag= */ source,
                LogLevel.DEBUG,
                msg -> {
                    msg.setBool1(isLaunchAnimationRunning);
                    return kotlin.Unit.INSTANCE;
                },
                msg -> "LaunchAnimRunning set to " + msg.getBool1()
        );
        mCurrentState.mIsLaunchAnimationRunning = isLaunchAnimationRunning;
        apply(mCurrentState);
    }

    private int getConfiguredBarHeight() {
        return mIsSingleBar
                ? getTaskbarHeight()
                : SystemBarUtils.getStatusBarHeight(mContext);
    }

    private int getConfiguredBarHeightForRotation(int rotation) {
        return mIsSingleBar
                ? getTaskbarHeight()
                : SystemBarUtils.getStatusBarHeightForRotation(mContext, rotation);
    }

    /** The height of the bar the launcher draws for the layout in use (PcBarSettings). */
    private int getTaskbarHeight() {
        return PcBarSettings.barHeightPx(mContext);
    }

    private int dpToPx(int dp) {
        return Math.round(dp * mContext.getResources().getDisplayMetrics().density);
    }

    /**
     * In the single bar the window is as wide as its contents. The launch animation container
     * only fills the window while the launch animation runs (see {@link #applyWidth}).
     */
    private void fitSingleBarToContent() {
        if (!mIsSingleBar) {
            return;
        }
        setContainerWidth(mLaunchAnimationContainer, ViewGroup.LayoutParams.WRAP_CONTENT);
        View container = getBackgroundView();
        container.setBackground(null);
        setContainerWidth(container, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * What the single bar's window follows while it is attached: the width its contents want, the
     * taskbar it sits on and the settings that place it there. All of it ends in
     * {@link #unfollowBar}: the controller of a removed display stayed among the taskbar's
     * listeners, and the next reveal of an auto hidden taskbar updated its removed window (#337).
     */
    private void followBar() {
        if (!mIsSingleBar) {
            if (isAutoHideTopBar()) {
                followTopBarAutoHide();
            }
            return;
        }
        // A window that provides insets is laid out by the window manager with no requested size,
        // and a WRAP_CONTENT width then becomes the display's: the width goes in pixels instead,
        // the width the contents want (measured without the window's limit, DesktopStatusBar).
        PcSingleBar.setContentWidthListener(mStatusBarWindowView, width -> {
            if (width > 0 && width != mContentWidth) {
                mContentWidth = width;
                // The classic layout and the dock make room for it in the taskbar.
                if (PcBarSettings.isClassicBar(mContext) || PcBarSettings.isDock(mContext)) {
                    PcBarSettings.writeStatusWidthPx(mContext, mDisplayId, width);
                }
                apply(mCurrentState);
            }
            return kotlin.Unit.INSTANCE;
        });
        mUnfollow.add(() -> PcSingleBar.setContentWidthListener(mStatusBarWindowView, null));
        observeNavWidth();
        // The taskbar hides for a fullscreen app: this half of the bar goes with it, out of sight
        // and out of the way of the app's touches. The listener gets the state at once.
        kotlin.jvm.functions.Function1<Boolean, kotlin.Unit> onTaskbarHidden = hidden -> {
            mTaskbarHidden = hidden;
            mAutoHideSlide.setHidden(hidden, /* animate= */ mIsAutoHideChange);
            apply(mCurrentState);
            return kotlin.Unit.INSTANCE;
        };
        PcSingleBar.addTaskbarHiddenListener(mDisplayId, onTaskbarHidden);
        mUnfollow.add(() -> PcSingleBar.removeTaskbarHiddenListener(mDisplayId, onTaskbarHidden));
        followAutoHide();
        // This window covers the end of the taskbar: the launcher's auto hide, which never sees the
        // pointer over it, is told when the pointer comes and goes (#313).
        mReportStatusExit.run();
        mStatusBarWindowView.setHoverObserver(this::onStatusWindowHover);
        mUnfollow.add(() -> mStatusBarWindowView.setHoverObserver(null));
        observeTaskbarAdded();
    }

    /**
     * With the auto hide of this display's taskbar on (Settings.Secure pc_taskbar_autohide, each
     * display its own), the taskbar says through Settings.System when it is shown over the apps
     * (PcBarSettings.barRevealedKey): this half of the bar shows and hides with it. Another
     * display's taskbar hides on its own, and its status half stays with it (#486).
     */
    private void followAutoHide() {
        Runnable report = () -> {
            // The taskbar's hidden listener runs within the report, if this changes its state.
            mIsAutoHideChange = true;
            PcSingleBar.reportAutoHidden(mDisplayId,
                    PcBarSettings.isTaskbarAutoHideOnDisplay(mContext, mDisplayId)
                            && !PcBarSettings.isBarRevealed(mContext, mDisplayId));
            mIsAutoHideChange = false;
        };
        report.run();
        observeSystemSetting(PcBarSettings.barRevealedKey(mDisplayId), report);
        // The display's own value, and the plain one it takes while it has none.
        observeSecureSetting(PcBarSettings.TASKBAR_AUTO_HIDE, report);
        String displayKey = PcBarSettings.displayOptionKey(
                mContext, PcBarSettings.TASKBAR_AUTO_HIDE, mDisplayId);
        if (!displayKey.equals(PcBarSettings.TASKBAR_AUTO_HIDE)) {
            observeSecureSetting(displayKey, report);
        }
        mUnfollow.add(() -> PcSingleBar.reportAutoHidden(mDisplayId, false));
    }

    /**
     * On another display the taskbar is a navigation bar panel too (Launcher3's
     * TaskbarManagerImpl), in this window's layer, and of two windows in a layer the one added last
     * is on top. A taskbar added after this window covered it: the window had a surface, its
     * contents laid out, and nothing of it showed, until SystemUI restarted and added it again
     * (#486). The taskbar says when it adds its window (PcBarSettings.taskbarAddedKey), and this
     * window is added again, on top of it.
     */
    private void observeTaskbarAdded() {
        if (mDisplayId == Display.DEFAULT_DISPLAY) {
            return;
        }
        observeSystemSetting(PcBarSettings.taskbarAddedKey(mDisplayId), this::raiseAboveTaskbar);
    }

    private void raiseAboveTaskbar() {
        if (!mIsAttached) {
            return;
        }
        mIsAttached = false;
        try {
            mWindowManager.removeViewImmediate(mStatusBarWindowView);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "Status window of display " + mDisplayId + " was not attached", e);
            return;
        }
        // A new token: the old one can still hold the leaving window for a moment, and a window
        // added to it would go back to the old place.
        mLp.token = new Binder();
        try {
            mWindowManager.addView(mStatusBarWindowView, mLp);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException e) {
            Log.w(TAG, "Status window of display " + mDisplayId + " not added again", e);
            return;
        }
        mIsAttached = true;
        apply(mCurrentState);
    }

    /** Ends {@link #followBar} and the window's pending moves: it is leaving the window manager. */
    private void unfollowBar() {
        mUnfollow.forEach(Runnable::run);
        mUnfollow.clear();
        mAutoHideSlide.reset();
        if (mFloatAnimator != null) {
            mFloatAnimator.cancel();
        }
        mHandler.removeCallbacks(mHideTop);
        mHandler.removeCallbacks(mReportStatusExit);
    }

    /**
     * An exit can carry the pointer's last position inside the window, so the position does not
     * tell whether the pointer left. A button pressed on the window ends the hover too, with the
     * pointer still there: it is over the window again once released, else it left after a while.
     */
    private void onStatusWindowHover(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
                mHandler.removeCallbacks(mReportStatusExit);
                if (PcBarSettings.isTaskbarAutoHideOnDisplay(mContext, mDisplayId)) {
                    PcBarSettings.writeStatusEnter(mContext, mDisplayId);
                }
                break;
            case MotionEvent.ACTION_HOVER_EXIT:
                mHandler.removeCallbacks(mReportStatusExit);
                if (event.getButtonState() != 0) {
                    mHandler.postDelayed(mReportStatusExit, TOUCH_HIDE_DELAY_MS);
                } else {
                    mReportStatusExit.run();
                }
                break;
            default:
                break;
        }
    }

    private void reportStatusExit() {
        if (PcBarSettings.isTaskbarAutoHideOnDisplay(mContext, mDisplayId)) {
            PcBarSettings.writeStatusExit(mContext, mDisplayId);
        }
    }

    /** Runs {@code action} on each change of the Settings.System {@code name}, until unfollowed. */
    private void observeSystemSetting(String name, Runnable action) {
        observeSetting(android.provider.Settings.System.getUriFor(name), action);
    }

    /** Runs {@code action} on each change of the Settings.Secure {@code name}, until unfollowed. */
    private void observeSecureSetting(String name, Runnable action) {
        observeSetting(android.provider.Settings.Secure.getUriFor(name), action);
    }

    private void observeSetting(android.net.Uri uri, Runnable action) {
        android.database.ContentObserver observer =
                new android.database.ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        action.run();
                    }
                };
        mContext.getContentResolver().registerContentObserver(uri, false, observer,
                android.os.UserHandle.USER_ALL);
        mUnfollow.add(() -> mContext.getContentResolver().unregisterContentObserver(observer));
    }

    /**
     * The classic layout sits before the taskbar's 3 buttons: the taskbar of this display says how
     * wide they are (PcBarSettings.navWidthKey, one per display: another display has another
     * density, #486) and this window moves to where they begin.
     */
    private void observeNavWidth() {
        mBottomGapPx = dpToPx(PcBarSettings.bottomGapDp(mContext));
        mMaxGapPx = mBottomGapPx;
        if (PcBarSettings.isDock(mContext)) {
            observeDockStatusEnd();
            observeAttach();
            return;
        }
        if (!PcBarSettings.isClassicBar(mContext)) {
            mNavWidthPx = dpToPx(PcBarSettings.SINGLE_BAR_STATUS_END_DP);
            observeAttach();
            return;
        }
        mNavWidthPx = PcBarSettings.readNavWidthPx(mContext, mDisplayId);
        observeSystemSetting(PcBarSettings.navWidthKey(mDisplayId), () -> {
            int width = PcBarSettings.readNavWidthPx(mContext, mDisplayId);
            if (width == mNavWidthPx) {
                return;
            }
            mNavWidthPx = width;
            apply(mCurrentState);
        });
    }

    /**
     * The dock of the single bar is centered and as wide as what it holds: the taskbar says where
     * its status area ends (PcBarSettings.DOCK_STATUS_END_PX) and this window moves there.
     */
    private void observeDockStatusEnd() {
        mNavWidthPx = PcBarSettings.readDockStatusEndPx(mContext, mDisplayId);
        observeSystemSetting(PcBarSettings.dockStatusEndKey(mDisplayId), () -> {
            int end = PcBarSettings.readDockStatusEndPx(mContext, mDisplayId);
            if (end == mNavWidthPx) {
                return;
            }
            mNavWidthPx = end;
            apply(mCurrentState);
        });
    }

    /**
     * A floating bar sits on the edge while the focused window is maximized (the shell reports it,
     * PcBarSettings.ATTACHED): the window follows the taskbar's own slide down and back, with the
     * same length and curve (Launcher3's PcBar).
     */
    private void observeAttach() {
        if (!PcBarSettings.isAttachMaximized(mContext)) {
            return;
        }
        mFloatProgress = PcBarSettings.isAttached(mContext, mDisplayId) ? 0f : 1f;
        applyFloatProgress(mFloatProgress);
        observeSystemSetting(PcBarSettings.attachedKey(mDisplayId),
                () -> floatTo(PcBarSettings.isAttached(mContext, mDisplayId) ? 0f : 1f));
    }

    private void floatTo(float target) {
        if (mFloatAnimator != null) {
            mFloatAnimator.cancel();
        }
        mFloatAnimator = android.animation.ValueAnimator.ofFloat(mFloatProgress, target);
        mFloatAnimator.setDuration(220);
        mFloatAnimator.setInterpolator(com.android.app.animation.Interpolators.EMPHASIZED);
        mFloatAnimator.addUpdateListener(a -> applyFloatProgress((float) a.getAnimatedValue()));
        mFloatAnimator.start();
    }

    private void applyFloatProgress(float progress) {
        mFloatProgress = progress;
        mBottomGapPx = Math.round(mMaxGapPx * progress);
        if (mIsSingleBar && !PcBarSettings.isDock(mContext)
                && !PcBarSettings.isClassicBar(mContext)) {
            // The single bar's side inset (10 dp) closes with the gap: the 8 dp padding stays.
            mNavWidthPx = dpToPx(PcBarSettings.SINGLE_BAR_STATUS_END_DP - 10)
                    + Math.round(dpToPx(10) * progress);
        }
        if (mCurrentState != null) {
            apply(mCurrentState);
        }
    }

    private void applyNavOffset(State state) {
        if (!mIsSingleBar) {
            return;
        }
        int x = state.mIsLaunchAnimationRunning ? 0 : mNavWidthPx;
        int y = state.mIsLaunchAnimationRunning ? 0 : mBottomGapPx;
        mLpChanged.x = x;
        mLpChanged.y = y;
        for (int rot = Surface.ROTATION_0; rot <= Surface.ROTATION_270; rot++) {
            mLpChanged.paramsForRotation[rot].x = x;
            mLpChanged.paramsForRotation[rot].y = y;
        }
    }

    private boolean isAutoHideTopBar() {
        return mIsTopBarAutoHide && !mIsSingleBar;
    }

    /** The top bar's height: only the edge strip while it is hidden by the auto hide. */
    private int visibleHeight(int barHeight) {
        return isAutoHideTopBar() && !mTopRevealed ? mEdgeHeight : barHeight;
    }

    /**
     * Auto hide of the top bar: it hides while a window fills the screen (the launcher reports it,
     * PcBarSettings.WINDOW_FILLS_SCREEN), and stays shown without one, since every other window is
     * kept below it. While it is hidden, the pointer reaching the edge strip (or a touch on it)
     * shows it over the window, and it hides again a moment after the pointer leaves it.
     */
    private void followTopBarAutoHide() {
        mIsScreenFilled = PcBarSettings.isScreenFilled(mContext, mDisplayId);
        mIsTopShown = !mIsScreenFilled;
        mTopRevealed = mIsTopShown;
        observeSystemSetting(PcBarSettings.windowFillsScreenKey(mDisplayId),
                this::onScreenFilledChanged);
        mStatusBarWindowView.setHoverObserver(this::onTopBarHover);
        mUnfollow.add(() -> mStatusBarWindowView.setHoverObserver(null));
        mStatusBarWindowView.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                setTopShown(true);
                hideTopAfter(TOUCH_HIDE_DELAY_MS);
            }
            return false;
        });
    }

    private void onScreenFilledChanged() {
        boolean isFilled = PcBarSettings.isScreenFilled(mContext, mDisplayId);
        if (isFilled == mIsScreenFilled) {
            return;
        }
        mIsScreenFilled = isFilled;
        if (!isFilled) {
            mHandler.removeCallbacks(mHideTop);
            setTopShown(true);
        } else if (!mIsPointerOnTop) {
            // With the pointer on the bar, it hides once the pointer leaves.
            hideTopAfter(HIDE_DELAY_MS);
        }
    }

    /** As {@link #onStatusWindowHover}: an exit's position does not tell whether it is one. */
    private void onTopBarHover(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                mIsPointerOnTop = true;
                mHandler.removeCallbacks(mHideTop);
                setTopShown(true);
                break;
            case MotionEvent.ACTION_HOVER_EXIT:
                mIsPointerOnTop = false;
                hideTopAfter(event.getButtonState() != 0 ? TOUCH_HIDE_DELAY_MS : HIDE_DELAY_MS);
                break;
            default:
                break;
        }
    }

    private void hideTopAfter(long delayMs) {
        mHandler.removeCallbacks(mHideTop);
        mHandler.postDelayed(mHideTop, delayMs);
    }

    private void setTopShown(boolean shown) {
        // A window that no longer fills the screen is below the bar: there is nothing to uncover.
        if (!shown && !mIsScreenFilled) {
            return;
        }
        // A launch animation or an open shade has the window at full height: it hides afterwards.
        if (!shown && mCurrentState.mIsLaunchAnimationRunning) {
            hideTopAfter(HIDE_DELAY_MS);
            return;
        }
        if (shown == mIsTopShown) {
            return;
        }
        mIsTopShown = shown;
        if (shown) {
            // The window is the bar's height from the start of the slide in to the end of the one
            // out, and the edge strip in between.
            mTopRevealed = true;
            apply(mCurrentState);
            mAutoHideSlide.showFromTop(mBarHeight);
        } else {
            mAutoHideSlide.hideToTop(mBarHeight, () -> {
                mTopRevealed = false;
                apply(mCurrentState);
                // Not drawn in the strip (applyTopEdgeContent), so back in place for what draws the
                // bar without showing it: a launch animation.
                mAutoHideSlide.reset();
            });
        }
    }

    private void applyTaskbarHidden() {
        if (!mIsSingleBar) {
            return;
        }
        mLpChanged.flags = mTaskbarHidden
                ? mLpChanged.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                : mLpChanged.flags & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    }

    private static void setContainerWidth(View view, int width) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        params.width = width;
        view.setLayoutParams(params);
    }

    private void applyWidth(State state) {
        if (!mIsSingleBar) {
            return;
        }
        int content = mContentWidth > 0 ? mContentWidth : ViewGroup.LayoutParams.WRAP_CONTENT;
        int width = state.mIsLaunchAnimationRunning ? ViewGroup.LayoutParams.MATCH_PARENT : content;
        mLpChanged.width = width;
        for (int rot = Surface.ROTATION_0; rot <= Surface.ROTATION_270; rot++) {
            mLpChanged.paramsForRotation[rot].width = width;
        }
        setContainerWidth(mLaunchAnimationContainer, state.mIsLaunchAnimationRunning
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * While the auto hide keeps only the edge strip, the bar is not drawn in it: the strip showed the
     * top rows of the icons, the date and the bar's background, cut off. The strip stays, empty, to
     * catch the pointer. A launch animation draws at full height, so the bar shows during it.
     */
    private void applyTopEdgeContent(State state) {
        if (!isAutoHideTopBar()) {
            return;
        }
        View bar = mStatusBarWindowView.findViewById(R.id.status_bar_container);
        if (bar != null) {
            bar.setAlpha(mTopRevealed || state.mIsLaunchAnimationRunning ? 1f : 0f);
        }
    }

    private void applyHeight(State state) {
        mLpChanged.height =
                state.mIsLaunchAnimationRunning
                        ? ViewGroup.LayoutParams.MATCH_PARENT : visibleHeight(mBarHeight);
        for (int rot = Surface.ROTATION_0; rot <= Surface.ROTATION_270; rot++) {
            int height = getConfiguredBarHeightForRotation(rot);
            mLpChanged.paramsForRotation[rot].height =
                    state.mIsLaunchAnimationRunning
                            ? ViewGroup.LayoutParams.MATCH_PARENT : visibleHeight(height);
            // The status bar height could change at runtime if one display has a cutout while
            // another doesn't (like some foldables). It could also change when using debug cutouts.
            // So, we need to re-fetch the height and re-apply it to the insets each time to avoid
            // bugs like b/290300359.
            InsetsFrameProvider[] providers = mLpChanged.paramsForRotation[rot].providedInsets;
            if (providers != null) {
                for (InsetsFrameProvider provider : providers) {
                    provider.setInsetsSize(getInsets(height));
                }
            }
        }
    }

    /**
     * Get the insets that should be applied to the status bar window given the current status bar
     * height.
     *
     * The status bar window height can sometimes be full-screen (see {@link #applyHeight(State)}.
     * However, the status bar *insets* should *not* be full-screen, because this would prevent apps
     * from drawing any content and can cause animations to be cancelled (see b/283958440). Instead,
     * the status bar insets should always be equal to the space occupied by the actual status bar
     * content -- setting the insets correctly will prevent window manager from unnecessarily
     * re-drawing this window and other windows. This method provides the correct insets.
     */
    private Insets getInsets(int height) {
        return mIsSingleBar || mIsTopBarAutoHide ? Insets.NONE : Insets.of(0, height, 0, 0);
    }

    private void apply(State state) {
        if (!mIsAttached) {
            return;
        }
        applyForceStatusBarVisibleFlag(state);
        applyHeight(state);
        applyTopEdgeContent(state);
        applyWidth(state);
        applyNavOffset(state);
        applyTaskbarHidden();
        if (mLp != null && mLp.copyFrom(mLpChanged) != 0) {
            mWindowManager.updateViewLayout(mStatusBarWindowView, mLp);
        }
    }

    private static class State {
        boolean mForceStatusBarVisible;
        boolean mIsLaunchAnimationRunning;
        boolean mOngoingProcessRequiresStatusBarVisible;
    }

    private void applyForceStatusBarVisibleFlag(State state) {
        mLogBuffer.log(
                /* tag= */ TAG,
                LogLevel.DEBUG,
                msg -> {
                    msg.setInt1(mDisplayId);
                    msg.setBool1(state.mForceStatusBarVisible);
                    msg.setBool2(state.mIsLaunchAnimationRunning);
                    msg.setBool3(state.mOngoingProcessRequiresStatusBarVisible);
                    return kotlin.Unit.INSTANCE;
                },
                msg ->
                        "Status bar window state(display=" + msg.getInt1() + "). "
                                + " ForcedVisible=" + msg.getBool1()
                                + " LaunchAnimRunning=" + msg.getBool2()
                                + " OngoingProcessRequiresVisible=" + msg.getBool3()
        );
        if (state.mForceStatusBarVisible
                || state.mIsLaunchAnimationRunning
                || state.mOngoingProcessRequiresStatusBarVisible) {
            mLpChanged.forciblyShownTypes |= WindowInsets.Type.statusBars();
        } else {
            mLpChanged.forciblyShownTypes &= ~WindowInsets.Type.statusBars();
        }
    }

    @AssistedFactory
    public interface Factory extends StatusBarWindowController.Factory {
        /** Creates a new instance. */
        @NonNull
        @Override
        StatusBarWindowControllerImpl create(
                @NonNull Context context,
                @NonNull WindowManager windowManager,
                @NonNull StatusBarConfigurationController statusBarConfigurationController,
                @NonNull StatusBarContentInsetsProvider contentInsetsProvider,
                int displayId);
    }

}
