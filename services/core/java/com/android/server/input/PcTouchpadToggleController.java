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

package com.android.server.input;

import android.annotation.NonNull;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.input.InputManager;
import android.hardware.input.InputSettings;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseBooleanArray;
import android.view.InputDevice;
import android.view.KeyEvent;

import java.util.Objects;

/**
 * The touchpad key of a laptop (Fn+F6 on an ASUS Vivobook): turns the built-in touchpad off and on.
 *
 * <p>Generic.kl turns the kernel's KEY_TOUCHPAD_TOGGLE, KEY_TOUCHPAD_ON and KEY_TOUCHPAD_OFF (asus-nb-wmi,
 * ideapad-laptop, hp-wmi and others send them) into F21, F22 and F23, and some firmware sends a plain
 * F21 from the i8042 keyboard. The keys count only when they come from a built-in device, and they never
 * reach apps. The touchpad is disabled the way tablet mode disables it.
 *
 * <p>Only the toggle (F21) is the user's choice, and only it is kept across restarts. ON and OFF
 * (F22, F23) report the state the embedded controller holds right now: ideapad-laptop sends OFF
 * when a convertible folds into tablet mode and ON when it unfolds, racing the tablet mode switch.
 * They apply until the next toggle, the next change of the setting, the next change of tablet mode
 * or the next restart, and are never stored: an OFF kept across restarts left a Lenovo Flex 5
 * without its touchpad at every boot and without a key to bring it back (#357). In tablet mode the
 * touchpad is left to {@link PcTabletModeController}; leaving tablet mode brings back the user's
 * choice.
 *
 * <p>A key held with Meta, Shift, Ctrl or Alt is a shortcut, not the touchpad key: the Copilot key of
 * the built-in keyboard sends Meta+Shift+F23, which must reach the assistant gesture (#345). The touchpad
 * keys come alone (the WMI hotkey devices have no modifiers of their own); Fn is not checked, since a
 * keyboard that reports it holds it for the touchpad key.
 */
final class PcTouchpadToggleController implements InputManager.InputDeviceListener {

    private static final String TAG = "PcTouchpadToggleController";

    // 1 while the user turned the built-in touchpad off with the toggle. A `settings put` applies
    // at once.
    private static final String SETTING_TOUCHPAD_OFF = "pc_touchpad_off";

    // Raised when the stored choice can no longer be trusted. 1: before #357 the embedded
    // controller's KEY_TOUCHPAD_OFF on a fold was stored as the user's choice.
    private static final String SETTING_TOUCHPAD_OFF_VERSION = "pc_touchpad_off_version";
    private static final int TOUCHPAD_OFF_VERSION = 1;

    // Modifiers that make the key a shortcut (Copilot: Meta+Shift+F23).
    private static final int SHORTCUT_MODIFIERS = KeyEvent.META_META_MASK | KeyEvent.META_SHIFT_MASK
            | KeyEvent.META_CTRL_MASK | KeyEvent.META_ALT_MASK;

    private final Context mContext;
    private final Handler mHandler;
    private final NativeInputManagerService mNative;

    // The touchpads this controller disabled: only these are enabled again.
    private final SparseBooleanArray mDisabledIds = new SparseBooleanArray();

    private InputManager mInputManager;
    private boolean mSystemReady;
    // The last KEY_TOUCHPAD_OFF / KEY_TOUCHPAD_ON of the embedded controller: true after an OFF.
    private boolean mEcOff;
    private boolean mTabletMode;

    PcTouchpadToggleController(@NonNull Context context, @NonNull Looper looper,
            @NonNull NativeInputManagerService nativeService) {
        mContext = context;
        mHandler = new Handler(looper);
        mNative = nativeService;
    }

    /** Called on the handler when the system is ready. */
    void systemRunning() {
        mInputManager = Objects.requireNonNull(mContext.getSystemService(InputManager.class));
        mInputManager.registerInputDeviceListener(this, mHandler);
        final ContentResolver resolver = mContext.getContentResolver();
        dropUntrustedChoice(resolver);
        resolver.registerContentObserver(Settings.Global.getUriFor(SETTING_TOUCHPAD_OFF), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        // A new choice replaces whatever the embedded controller reported.
                        mEcOff = false;
                        update();
                    }
                }, UserHandle.USER_ALL);
        resolver.registerContentObserver(Settings.Global.getUriFor(InputSettings.PC_TABLET_MODE),
                false, new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                }, UserHandle.USER_ALL);
        mTabletMode = InputSettings.isPcTabletModeEnabled(mContext);
        mSystemReady = true;
        update();
    }

    /** A choice stored by an older version may not be the user's: the touchpad starts on, once. */
    private static void dropUntrustedChoice(@NonNull ContentResolver resolver) {
        if (Settings.Global.getInt(resolver, SETTING_TOUCHPAD_OFF_VERSION, 0)
                >= TOUCHPAD_OFF_VERSION) {
            return;
        }
        Slog.i(TAG, "Dropping the touchpad choice stored before version " + TOUCHPAD_OFF_VERSION);
        Settings.Global.putInt(resolver, SETTING_TOUCHPAD_OFF, 0);
        Settings.Global.putInt(resolver, SETTING_TOUCHPAD_OFF_VERSION, TOUCHPAD_OFF_VERSION);
    }

    /**
     * Whether the key is the touchpad key of a built-in device, which the controller takes. Any
     * thread (the input reader's).
     */
    boolean interceptKey(@NonNull KeyEvent event) {
        final int keyCode = event.getKeyCode();
        if (keyCode != KeyEvent.KEYCODE_F21 && keyCode != KeyEvent.KEYCODE_F22
                && keyCode != KeyEvent.KEYCODE_F23) {
            return false;
        }
        if ((event.getMetaState() & SHORTCUT_MODIFIERS) != 0) {
            return false;
        }
        final InputDevice device = event.getDevice();
        if (device == null || device.isExternal() || device.isVirtual()) {
            return false;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            mHandler.post(() -> onTouchpadKey(keyCode));
        }
        return true;
    }

    private void onTouchpadKey(int keyCode) {
        if (!mSystemReady) {
            return;
        }
        followTabletMode();
        if (keyCode == KeyEvent.KEYCODE_F21) {
            onToggleKey();
            return;
        }
        onEcState(keyCode == KeyEvent.KEYCODE_F23);
    }

    /** The user's touchpad key: the only key that changes the choice kept across restarts. */
    private void onToggleKey() {
        // Tablet mode has the touchpad off already, and leaving it brings back the user's choice.
        if (mTabletMode) {
            return;
        }
        final boolean off = !isEffectivelyOff();
        Slog.i(TAG, "Built-in touchpad " + (off ? "off" : "on"));
        mEcOff = false;
        Settings.Global.putInt(mContext.getContentResolver(), SETTING_TOUCHPAD_OFF, off ? 1 : 0);
        update();
    }

    /**
     * KEY_TOUCHPAD_OFF / KEY_TOUCHPAD_ON: the embedded controller's state right now. Applied, never
     * stored, and taken in tablet mode too: an ON dropped while the fold was still on record would
     * leave the OFF of the fold in force.
     */
    private void onEcState(boolean off) {
        Slog.i(TAG, "Embedded controller reports the touchpad " + (off ? "off" : "on"));
        mEcOff = off;
        update();
    }

    /** Entering or leaving tablet mode drops the embedded controller's report. */
    private void followTabletMode() {
        final boolean tabletMode = InputSettings.isPcTabletModeEnabled(mContext);
        if (tabletMode == mTabletMode) {
            return;
        }
        mTabletMode = tabletMode;
        mEcOff = false;
    }

    private boolean isEffectivelyOff() {
        return !mTabletMode && (isOff() || mEcOff);
    }

    private boolean isOff() {
        return Settings.Global.getInt(mContext.getContentResolver(), SETTING_TOUCHPAD_OFF, 0) == 1;
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        update();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        mDisabledIds.delete(deviceId);
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        update();
    }

    private void update() {
        if (!mSystemReady) {
            return;
        }
        followTabletMode();
        final boolean off = isEffectivelyOff();
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            if (device != null) {
                apply(device, off);
            }
        }
    }

    private void apply(@NonNull InputDevice device, boolean off) {
        final int deviceId = device.getId();
        if (off && device.isEnabled() && isBuiltInTouchpad(device)) {
            Slog.i(TAG, "Disabling touchpad " + deviceId);
            mDisabledIds.put(deviceId, true);
            mNative.disableInputDevice(deviceId);
            return;
        }
        if (!off && mDisabledIds.get(deviceId) && !device.isEnabled()) {
            Slog.i(TAG, "Enabling touchpad " + deviceId);
            mDisabledIds.delete(deviceId);
            mNative.enableInputDevice(deviceId);
        }
    }

    private static boolean isBuiltInTouchpad(@NonNull InputDevice device) {
        return !device.isVirtual() && !device.isExternal() && !device.isFullKeyboard()
                && !device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)
                && (device.supportsSource(InputDevice.SOURCE_TOUCHPAD)
                        || device.supportsSource(InputDevice.SOURCE_MOUSE));
    }

    void dump(IndentingPrintWriter ipw) {
        ipw.println(TAG + ": off=" + isOff() + " ecOff=" + mEcOff + " tabletMode=" + mTabletMode
                + " disabledDeviceIds=" + mDisabledIds);
    }
}
