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
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.input.InputManager;
import android.hardware.input.InputSettings;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseBooleanArray;
import android.view.Display;
import android.view.InputDevice;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/**
 * The switch that turns a PC's built-in touchscreen off
 * ({@link InputSettings#PC_TOUCHSCREEN_OFF}), for a damaged panel that touches by itself (#400).
 * The touchscreen is disabled in the input reader, as tablet mode disables the keyboard, so no
 * app sees its touches.
 *
 * <p>The choice is kept across restarts. A touchscreen that comes back with a new device id
 * (i2c-hid probes it again on resume, a USB panel re-enumerates) is disabled again when it is
 * added. External touch monitors are left alone, and so are touchpads: they belong to
 * {@link PcTouchpadToggleController}. A panel that also reports a stylus is still the panel and
 * is turned off with it, and so is a pen digitizer with an input device of its own: Android
 * reports both as a touchscreen with a stylus.
 *
 * <p>Tablet mode needs an enabled touchscreen ({@link InputSettings#isPcTabletModeAvailable}), so
 * while the built-in one is off it stays out of tablet mode and never takes the keyboard and
 * touchpad away. {@link PcTabletModeController} never enables a touchscreen.
 */
final class PcTouchscreenToggleController implements InputManager.InputDeviceListener {

    private static final String TAG = "PcTouchscreenToggleController";

    // BUS_USB of linux/input.h.
    private static final int BUS_USB = 0x03;

    private final Context mContext;
    private final Handler mHandler;
    private final NativeInputManagerService mNative;

    // The touchscreens this controller disabled: only these are enabled again.
    private final SparseBooleanArray mDisabledIds = new SparseBooleanArray();

    private InputManager mInputManager;
    private boolean mSystemReady;
    private boolean mSeen;

    PcTouchscreenToggleController(@NonNull Context context, @NonNull Looper looper,
            @NonNull NativeInputManagerService nativeService) {
        mContext = context;
        mHandler = new Handler(looper);
        mNative = nativeService;
    }

    /** Called on the handler when the system is ready. */
    void systemRunning() {
        mInputManager = Objects.requireNonNull(mContext.getSystemService(InputManager.class));
        mInputManager.registerInputDeviceListener(this, mHandler);
        mContext.getContentResolver().registerContentObserver(
                Settings.Global.getUriFor(InputSettings.PC_TOUCHSCREEN_OFF), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                }, UserHandle.USER_ALL);
        mSeen = Settings.Global.getInt(mContext.getContentResolver(),
                InputSettings.PC_TOUCHSCREEN_SEEN, 0) != 0;
        mSystemReady = true;
        update();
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
        final boolean off = InputSettings.isPcTouchscreenOff(mContext);
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            if (device != null) {
                apply(device, off);
            }
        }
    }

    private void apply(@NonNull InputDevice device, boolean off) {
        final int deviceId = device.getId();
        if (!off) {
            if (mDisabledIds.get(deviceId) && !device.isEnabled()) {
                Slog.i(TAG, "Enabling touchscreen " + deviceId);
                mDisabledIds.delete(deviceId);
                mNative.enableInputDevice(deviceId);
            }
            // Settings shows the switch once a built-in touchscreen was seen.
            if (!mSeen && isBuiltInTouchscreen(device)) {
                markSeen();
            }
            return;
        }
        if (device.isEnabled() && isBuiltInTouchscreen(device)) {
            Slog.i(TAG, "Disabling touchscreen " + deviceId);
            mDisabledIds.put(deviceId, true);
            mNative.disableInputDevice(deviceId);
        }
    }

    private void markSeen() {
        Slog.i(TAG, "Built-in touchscreen seen");
        mSeen = true;
        Settings.Global.putInt(mContext.getContentResolver(), InputSettings.PC_TOUCHSCREEN_SEEN, 1);
    }

    /**
     * A touchscreen built into the PC. Android counts every USB device as external, and many
     * laptops put their panel's touch controller on an internal USB port, so a USB touchscreen
     * counts when the kernel reports it fixed (see {@link #isFixedUsbDevice}). The touchscreen of
     * another display (a virtual device's, a monitor tied to its port) is not the panel; the
     * uinput touchscreen iptsd makes for a Surface is.
     */
    private boolean isBuiltInTouchscreen(@NonNull InputDevice device) {
        if (device.isVirtual() || !device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) {
            return false;
        }
        final int displayId = device.getAssociatedDisplayId();
        if (displayId != Display.INVALID_DISPLAY && displayId != Display.DEFAULT_DISPLAY) {
            return false;
        }
        if (!device.isExternal()) {
            return true;
        }
        return device.getDeviceBus() == BUS_USB
                && isFixedUsbDevice(mNative.getSysfsRootPath(device.getId()));
    }

    /**
     * Whether every USB device between the input device and the root hub is fixed: the firmware
     * (ACPI _UPC/_PLD, or the xHCI port's Device Removable bit) marks the port hard-wired. A touch
     * monitor's controller can sit on a fixed port of the monitor's own hub, but that hub is
     * plugged into a removable port, so it does not count.
     */
    private static boolean isFixedUsbDevice(String sysfsRootPath) {
        if (sysfsRootPath == null) {
            return false;
        }
        boolean sawUsbDevice = false;
        for (File dir = new File(sysfsRootPath); dir != null; dir = dir.getParentFile()) {
            // The root hub (usb1, usb2...) ends the chain.
            if (dir.getName().matches("usb\\d+")) {
                return sawUsbDevice;
            }
            final File removable = new File(dir, "removable");
            if (!removable.isFile()) {
                continue;
            }
            if (!"fixed".equals(readAttribute(removable))) {
                return false;
            }
            sawUsbDevice = true;
        }
        return false;
    }

    private static String readAttribute(@NonNull File file) {
        try {
            return FileUtils.readTextFile(file, 32, null).trim();
        } catch (IOException e) {
            Slog.w(TAG, "Cannot read " + file, e);
            return null;
        }
    }

    void dump(IndentingPrintWriter ipw) {
        ipw.println(TAG + ": off=" + InputSettings.isPcTouchscreenOff(mContext) + " seen=" + mSeen
                + " disabledDeviceIds=" + mDisabledIds);
    }
}
