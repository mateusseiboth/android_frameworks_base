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

import static com.android.server.input.InputManagerService.KEY_STATE_DOWN;
import static com.android.server.input.InputManagerService.KEY_STATE_UNKNOWN;
import static com.android.server.input.InputManagerService.SW_LID;
import static com.android.server.input.InputManagerService.SW_TABLET_MODE;

import android.annotation.NonNull;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.input.InputManager;
import android.hardware.input.InputSettings;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseBooleanArray;
import android.view.InputDevice;
import android.view.KeyCharacterMap;

import com.android.internal.annotations.GuardedBy;

import java.util.Objects;

/**
 * Tablet mode of a PC with a touchscreen ({@link InputSettings#PC_TABLET_MODE}): the built-in
 * keyboard and touchpad are disabled and hidden from apps, so games show their touch controls
 * instead of their keyboard and mouse layout. External keyboards and mice keep working.
 *
 * <p>Settings and the quick settings tile switch it on any PC with a touchscreen. On a 2-in-1 the
 * kernel's tablet mode switch turns it on when the screen folds back and off when it unfolds.
 */
final class PcTabletModeController implements InputManager.InputDeviceListener {

    private static final String TAG = "PcTabletModeController";

    // The last tablet mode switch state followed (1 folded, 0 not). Kept so that a fold or unfold
    // while the PC was off still counts at the next start, and a manual change that disagrees
    // with a switch that has not moved since is kept.
    private static final String SETTING_LAST_SWITCH = "pc_tablet_mode_switch";

    private final Context mContext;
    private final Handler mHandler;
    private final NativeInputManagerService mNative;

    // Written on the handler, read by binder threads that filter what apps see.
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final SparseBooleanArray mHiddenDeviceIds = new SparseBooleanArray();

    private InputManager mInputManager;
    private boolean mSystemReady;
    private volatile boolean mOn;

    PcTabletModeController(@NonNull Context context, @NonNull Looper looper,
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
                Settings.Global.getUriFor(InputSettings.PC_TABLET_MODE), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                }, UserHandle.USER_ALL);
        mSystemReady = true;

        final int switchState = mNative.getSwitchState(-1, InputDevice.SOURCE_ANY,
                SW_TABLET_MODE);
        if (switchState != KEY_STATE_UNKNOWN) {
            onTabletModeSwitchChanged(switchState == KEY_STATE_DOWN);
        }
        update();
    }

    /** Called on the handler when the kernel reports the tablet mode switch. */
    void onTabletModeSwitchChanged(boolean inTabletMode) {
        if (!mSystemReady) {
            return;
        }
        final ContentResolver resolver = mContext.getContentResolver();
        final int state = inTabletMode ? 1 : 0;
        if (Settings.Global.getInt(resolver, SETTING_LAST_SWITCH, 0) == state) {
            return;
        }
        Settings.Global.putInt(resolver, SETTING_LAST_SWITCH, state);
        if (!InputSettings.isPcTabletModeAvailable(mContext)) {
            return;
        }
        Slog.i(TAG, "Tablet mode switch " + (inTabletMode ? "on" : "off"));
        InputSettings.setPcTabletModeEnabled(mContext, inTabletMode);
    }

    /** Whether apps must not see the device: tablet mode has it disabled. Any thread. */
    boolean isHiddenFromApps(int deviceId) {
        synchronized (mLock) {
            return mHiddenDeviceIds.get(deviceId);
        }
    }

    /**
     * What an app sees of the device. In tablet mode a touchscreen is only a touchscreen: the
     * keyboard, d-pad and gamepad sources of a HID keyboard collection merged into it would
     * make a game switch to its controller layout. Any thread.
     */
    @NonNull
    InputDevice filterForApp(@NonNull InputDevice device) {
        if (!mOn || !device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) {
            return device;
        }
        return withoutKeySources(device);
    }

    /**
     * A copy of the device without its keyboard, d-pad and gamepad sources. InputDevice has no
     * setter for them, so the copy goes through a parcel, with the two fields rewritten in place:
     * they follow the key character map and the device's identity, in InputDevice's own order.
     */
    @NonNull
    private static InputDevice withoutKeySources(@NonNull InputDevice device) {
        final Parcel parcel = Parcel.obtain();
        try {
            device.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            KeyCharacterMap.CREATOR.createFromParcel(parcel);
            parcel.readInt(); // id
            parcel.readInt(); // generation
            parcel.readInt(); // controller number
            parcel.readString(); // name
            parcel.readInt(); // vendor id
            parcel.readInt(); // product id
            parcel.readInt(); // bus
            parcel.readString(); // descriptor
            parcel.readInt(); // external
            parcel.readInt(); // virtual
            final int position = parcel.dataPosition();
            final int sources = parcel.readInt();
            parcel.setDataPosition(position);
            parcel.writeInt(sources & ~(InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD
                    | InputDevice.SOURCE_GAMEPAD));
            parcel.writeInt(InputDevice.KEYBOARD_TYPE_NONE);
            parcel.setDataPosition(0);
            final InputDevice copy = InputDevice.CREATOR.createFromParcel(parcel);
            // Anything off in the layout above shows here, and the app gets the device unchanged.
            return copy.getId() == device.getId() && copy.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)
                    ? copy : device;
        } finally {
            parcel.recycle();
        }
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        update();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        synchronized (mLock) {
            mHiddenDeviceIds.delete(deviceId);
        }
        update();
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        update();
    }

    private void update() {
        if (!mSystemReady) {
            return;
        }
        // Without a touchscreen nothing would be left to type or point with, so tablet mode
        // waits for one (a touchscreen can drop off the bus for a moment on resume).
        final boolean on = InputSettings.isPcTabletModeEnabled(mContext)
                && InputSettings.isPcTabletModeAvailable(mContext);
        mOn = on;
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            // A device something else disabled stays as it is, tablet mode never enables it.
            if (device != null) {
                setHidden(deviceId, on && (isHiddenFromApps(deviceId)
                        || (device.isEnabled() && isBuiltIn(device))));
            }
        }
    }

    /** A built-in keyboard, touchpad or pointing stick, which tablet mode turns off. */
    private boolean isBuiltIn(@NonNull InputDevice device) {
        if (device.isVirtual() || device.isExternal()
                || device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) {
            return false;
        }
        // The device that reports the fold or the lid has to keep reporting them.
        final int id = device.getId();
        if (mNative.getSwitchState(id, InputDevice.SOURCE_ANY, SW_TABLET_MODE) != KEY_STATE_UNKNOWN
                || mNative.getSwitchState(id, InputDevice.SOURCE_ANY, SW_LID)
                        != KEY_STATE_UNKNOWN) {
            return false;
        }
        return device.isFullKeyboard()
                || device.supportsSource(InputDevice.SOURCE_MOUSE)
                || device.supportsSource(InputDevice.SOURCE_TOUCHPAD);
    }

    private void setHidden(int deviceId, boolean hidden) {
        synchronized (mLock) {
            if (mHiddenDeviceIds.get(deviceId) == hidden) {
                return;
            }
            // Before the device is disabled: the device change that follows must already leave
            // it out of what apps see, and bring it back once it is enabled again.
            if (hidden) {
                mHiddenDeviceIds.put(deviceId, true);
            } else {
                mHiddenDeviceIds.delete(deviceId);
            }
        }
        Slog.i(TAG, (hidden ? "Disabling " : "Enabling ") + "input device " + deviceId);
        if (hidden) {
            mNative.disableInputDevice(deviceId);
        } else {
            mNative.enableInputDevice(deviceId);
        }
    }

    void dump(IndentingPrintWriter ipw) {
        ipw.println(TAG + ":");
        ipw.increaseIndent();
        synchronized (mLock) {
            ipw.println("hiddenDeviceIds=" + mHiddenDeviceIds);
        }
        ipw.decreaseIndent();
    }
}
