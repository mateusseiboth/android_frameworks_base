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
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.input.InputManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.input.InputSettings;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.ArraySet;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseBooleanArray;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import com.android.internal.annotations.GuardedBy;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Tablet mode of a PC with a touchscreen ({@link InputSettings#PC_TABLET_MODE}): the built-in
 * keyboard and touchpad are disabled and hidden from apps, so games show their touch controls
 * instead of their keyboard and mouse layout. External keyboards and mice keep working.
 *
 * <p>Settings and the quick settings tile switch it on any PC with a touchscreen. On a 2-in-1 the
 * kernel's tablet mode switch turns it on when the screen folds back and off when it unfolds.
 *
 * <p>A built-in keyboard that also carries the tablet's buttons (the volume keys of a Chuwi UBook
 * come through the i8042 keyboard) is not disabled: it stays on, hidden from apps, and only its
 * volume, power, sleep and wake keys get through. Devices that are not keyboards (the power
 * button, soc_button_array, gpio-keys, Intel HID buttons) are never touched.
 */
final class PcTabletModeController implements InputManager.InputDeviceListener {

    private static final String TAG = "PcTabletModeController";

    // The last tablet mode switch state followed (1 folded, 0 not). Kept so that a fold or unfold
    // while the PC was off still counts at the next start, and a manual change that disagrees
    // with a switch that has not moved since is kept.
    private static final String SETTING_LAST_SWITCH = "pc_tablet_mode_switch";

    // Secure setting the key mapper writes (WRITE_SECURE_SETTINGS) while it hides the keyboard and
    // mouse from the game in front: the game's uid, or 0 for none. The devices stay enabled so the
    // mapper keeps receiving their events; apps are told there is no keyboard or mouse, and the
    // input dispatcher keeps their events from that uid's windows.
    static final String SETTING_KEYMAPPER_HIDE_UID = "pc_keymapper_hide_uid";

    // The keys of a built-in keyboard that stay alive in tablet mode: the tablet's hardware buttons,
    // and the volume and brightness keys a folded 2-in-1 still reaches.
    private static final Set<Integer> BUTTON_KEYS = new ArraySet<>(List.of(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_BRIGHTNESS_UP, KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP));
    private static final int[] BUTTON_KEY_CODES = {KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_BRIGHTNESS_UP, KeyEvent.KEYCODE_BRIGHTNESS_DOWN};

    private final Context mContext;
    private final Handler mHandler;
    private final NativeInputManagerService mNative;
    private final Runnable mOnKeyFilterChanged;
    private final Runnable mOnAppDevicesChanged;

    // Written on the handler, read by binder threads that filter what apps see.
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final SparseBooleanArray mHiddenDeviceIds = new SparseBooleanArray();
    // The hidden devices that stay enabled for their buttons, with every other key dropped.
    @GuardedBy("mLock")
    private final SparseBooleanArray mKeyFilteredDeviceIds = new SparseBooleanArray();
    // The keyboards and mice hidden for the key mapper's game, still enabled.
    @GuardedBy("mLock")
    private final SparseBooleanArray mKeyMapperDeviceIds = new SparseBooleanArray();

    private InputManager mInputManager;
    private boolean mSystemReady;
    private volatile boolean mOn;
    private volatile int mKeyMapperUid;

    PcTabletModeController(@NonNull Context context, @NonNull Looper looper,
            @NonNull NativeInputManagerService nativeService,
            @NonNull Runnable onKeyFilterChanged, @NonNull Runnable onAppDevicesChanged) {
        mOnKeyFilterChanged = onKeyFilterChanged;
        mOnAppDevicesChanged = onAppDevicesChanged;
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
        mContext.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(SETTING_KEYMAPPER_HIDE_UID), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                }, UserHandle.USER_ALL);
        // A value left by a mapper that died with the system is stale at boot.
        setKeyMapperUid(0);
        mSystemReady = true;

        followSwitchOf(-1);
        update();
    }

    /**
     * Reads the tablet mode switch of a device (-1: any) and follows it. A device that appears
     * after the first fold (intel-hid creates its switch device at the first event on a laptop
     * outside its allow list) already holds the state the kernel set, and the input reader only
     * reports changes after it opened the device, so that first fold would never be seen. A state
     * that matches the last one followed does nothing, so a re-added device or the tile never
     * fights the switch.
     */
    private void followSwitchOf(int deviceId) {
        final int switchState = mNative.getSwitchState(deviceId, InputDevice.SOURCE_ANY,
                SW_TABLET_MODE);
        if (switchState != KEY_STATE_UNKNOWN) {
            onTabletModeSwitchChanged(switchState == KEY_STATE_DOWN);
        }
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
            return mHiddenDeviceIds.get(deviceId) || mKeyMapperDeviceIds.get(deviceId);
        }
    }

    private boolean isHiddenByTabletMode(int deviceId) {
        synchronized (mLock) {
            return mHiddenDeviceIds.get(deviceId);
        }
    }

    /**
     * The focus moved to a window of this uid (-1: none). The key mapper's hiding ends when the
     * game is no longer in front; the mapper switches it on again when the game returns.
     */
    void onFocusedUidChanged(int uid) {
        if (mKeyMapperUid == 0 || UserHandle.getAppId(uid) == UserHandle.getAppId(mKeyMapperUid)) {
            return;
        }
        Slog.i(TAG, "Focus left uid " + mKeyMapperUid + ", showing the keyboard and mouse again");
        setKeyMapperUid(0);
    }

    private void setKeyMapperUid(int uid) {
        try {
            Settings.Secure.putIntForUser(mContext.getContentResolver(),
                    SETTING_KEYMAPPER_HIDE_UID, uid, UserHandle.USER_CURRENT);
        } catch (RuntimeException e) {
            Slog.w(TAG, "Cannot write " + SETTING_KEYMAPPER_HIDE_UID, e);
        }
    }

    private int readKeyMapperUid() {
        return Math.max(0, Settings.Secure.getIntForUser(mContext.getContentResolver(),
                SETTING_KEYMAPPER_HIDE_UID, 0, UserHandle.USER_CURRENT));
    }

    /**
     * Whether the key comes from a built-in keyboard kept on only for its buttons and is not one
     * of them. Any thread (the input reader's).
     */
    boolean isKeyDropped(@NonNull KeyEvent event) {
        if (!mOn || BUTTON_KEYS.contains(event.getKeyCode())) {
            return false;
        }
        synchronized (mLock) {
            return mKeyFilteredDeviceIds.get(event.getDeviceId());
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
        followSwitchOf(deviceId);
        update();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        synchronized (mLock) {
            mHiddenDeviceIds.delete(deviceId);
            mKeyFilteredDeviceIds.delete(deviceId);
            mKeyMapperDeviceIds.delete(deviceId);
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
        final boolean changed = on != mOn;
        mOn = on;
        if (changed) {
            applyAutoRotate(on);
        }
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            // A device something else disabled stays as it is, tablet mode never enables it.
            if (device != null) {
                setHidden(deviceId, on && (isHiddenByTabletMode(deviceId)
                        || (device.isEnabled() && isBuiltIn(device))));
            }
        }
        updateKeyMapperHidden();
    }

    /**
     * Tablet mode turns Auto-rotate on, so the screen follows the device when it is turned around,
     * and laptop mode puts the screen back upright and locked, as a laptop's is. The default of
     * Auto-rotate is off, which kept a convertible's screen still in tablet mode. A PC without an
     * accelerometer keeps what the user chose.
     */
    private void applyAutoRotate(boolean tabletMode) {
        final SensorManager sensors = mContext.getSystemService(SensorManager.class);
        if (sensors == null || sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) {
            Slog.i(TAG, "No accelerometer: Auto-rotate stays as the user left it");
            return;
        }
        Slog.i(TAG, "Tablet mode " + tabletMode + ": Auto-rotate " + (tabletMode ? "on" : "off"));
        final ContentResolver resolver = mContext.getContentResolver();
        final int user = ActivityManager.getCurrentUser();
        Settings.System.putIntForUser(resolver, Settings.System.ACCELEROMETER_ROTATION,
                tabletMode ? 1 : 0, user);
        if (!tabletMode) {
            Settings.System.putIntForUser(resolver, Settings.System.USER_ROTATION, 0, user);
        }
    }

    /**
     * Hides every keyboard and mouse from apps while the key mapper asks for it, without
     * disabling them, and tells the dispatcher which uid's windows stop receiving their events.
     */
    private void updateKeyMapperHidden() {
        final int uid = readKeyMapperUid();
        mKeyMapperUid = uid;
        mNative.setKeyMapperHiddenUid(uid > 0 ? uid : -1);
        final SparseBooleanArray hidden = new SparseBooleanArray();
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            if (uid > 0 && device != null && isKeyboardOrMouse(device)) {
                hidden.put(deviceId, true);
            }
        }
        synchronized (mLock) {
            if (sameIds(hidden, mKeyMapperDeviceIds)) {
                return;
            }
            mKeyMapperDeviceIds.clear();
            for (int i = 0; i < hidden.size(); i++) {
                mKeyMapperDeviceIds.put(hidden.keyAt(i), true);
            }
        }
        Slog.i(TAG, "Key mapper hides " + hidden.size() + " keyboards and mice from uid " + uid);
        mOnKeyFilterChanged.run();
        mOnAppDevicesChanged.run();
    }

    private static boolean sameIds(SparseBooleanArray a, SparseBooleanArray b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.keyAt(i) != b.keyAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isKeyboardOrMouse(@NonNull InputDevice device) {
        return !device.isVirtual() && !device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)
                && (device.isFullKeyboard() || device.supportsSource(InputDevice.SOURCE_MOUSE)
                        || device.supportsSource(InputDevice.SOURCE_TOUCHPAD));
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

    /**
     * A built-in device that carries the volume keys: its buttons must outlive tablet mode. Not
     * only full keyboards: a touchpad or pointing stick that shares its device node with the
     * tablet's buttons would otherwise take the volume keys down with it.
     */
    private boolean hasButtonKeys(@NonNull InputDevice device) {
        final boolean[] exists = new boolean[BUTTON_KEY_CODES.length];
        mNative.hasKeys(device.getId(), InputDevice.SOURCE_ANY, BUTTON_KEY_CODES, exists);
        for (boolean found : exists) {
            if (found) {
                return true;
            }
        }
        return false;
    }

    private void setHidden(int deviceId, boolean hidden) {
        final InputDevice device = mInputManager.getInputDevice(deviceId);
        final boolean keepEnabled = hidden && device != null && hasButtonKeys(device);
        final boolean wasKeyFiltered;
        synchronized (mLock) {
            if (mHiddenDeviceIds.get(deviceId) == hidden) {
                return;
            }
            wasKeyFiltered = mKeyFilteredDeviceIds.get(deviceId);
            // Before the device is disabled: the device change that follows must already leave
            // it out of what apps see, and bring it back once it is enabled again.
            if (hidden) {
                mHiddenDeviceIds.put(deviceId, true);
            } else {
                mHiddenDeviceIds.delete(deviceId);
            }
            if (keepEnabled) {
                mKeyFilteredDeviceIds.put(deviceId, true);
            } else {
                mKeyFilteredDeviceIds.delete(deviceId);
            }
        }
        if (keepEnabled || wasKeyFiltered) {
            Slog.i(TAG, (hidden ? "Filtering keys of " : "Unfiltering keys of ")
                    + "input device " + deviceId);
            // The device stays enabled, so no device change follows: the window manager has to
            // count keyboards again by itself.
            mOnKeyFilterChanged.run();
            return;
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
            ipw.println("keyFilteredDeviceIds=" + mKeyFilteredDeviceIds);
            ipw.println("keyMapperHidesUid=" + mKeyMapperUid
                    + " devices=" + mKeyMapperDeviceIds);
        }
        ipw.decreaseIndent();
    }
}
