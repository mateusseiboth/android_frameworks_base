/*
 * Copyright 2024 The Android Open Source Project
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

import static android.hardware.input.InputGestureData.createKeyTrigger;

import static com.android.hardware.input.Flags.enableContextualInputTrigger;
import static com.android.hardware.input.Flags.enableColorInversionKeyGestures;
import static com.android.hardware.input.Flags.enableNoteTakingKeyboardShortcut;
import static com.android.hardware.input.Flags.enablePartialScreenshotKeyboardShortcut;
import static com.android.hardware.input.Flags.enableQuickSettingsPanelShortcut;
import static com.android.hardware.input.Flags.enableSelectToSpeakKeyGestures;
import static com.android.hardware.input.Flags.enableTalkbackKeyGestures;
import static com.android.hardware.input.Flags.keyboardBacklightShortcuts;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.role.RoleManager;
import android.content.Context;
import android.hardware.input.InputGestureData;
import android.hardware.input.InputManager;
import android.hardware.input.KeyGestureEvent;
import android.util.IndentingPrintWriter;
import android.util.SparseArray;
import android.view.KeyEvent;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A thread-safe component of {@link InputManagerService} responsible for managing pre-defined input
 * gestures and custom gestures defined by other system components using Input APIs.
 *
 * TODO(b/365064144): Add implementation to persist data.
 *
 */
final class InputGestureManager {
    private static final String TAG = "InputGestureManager";

    private static final int KEY_GESTURE_META_MASK =
            KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON
                    | KeyEvent.META_META_ON;

    private final Context mContext;

    private static final Object mGestureLock = new Object();
    @GuardedBy("mGestureLock")
    private final SparseArray<Map<InputGestureData.Trigger, InputGestureData>>
            mCustomInputGestures = new SparseArray<>();

    @GuardedBy("mGestureLock")
    private final Map<InputGestureData.Trigger, InputGestureData> mSystemShortcuts =
            new HashMap<>();

    @GuardedBy("mGestureLock")
    private final Set<InputGestureData.Trigger> mBlockListedTriggers = new HashSet<>(Set.of(
            createKeyTrigger(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_Z,
                    KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON),
            createKeyTrigger(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_Y, KeyEvent.META_CTRL_ON),
            createKeyTrigger(KeyEvent.KEYCODE_LANGUAGE_SWITCH, KeyEvent.META_SHIFT_ON)
    ));

    // PC (#376): defaults that KeyGestureController handles in code, after the focused app.
    // Listed so the user can move or turn them off like the system shortcuts above: a custom
    // gesture on one of these triggers takes it from the default.
    private static final Map<InputGestureData.Trigger, InputGestureData> PC_CODE_SHORTCUTS =
            toTriggerMap(List.of(
                    createKeyGesture(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_LANGUAGE_SWITCH,
                            /* allowCaptureByFocusedWindow = */true),
                    createKeyGesture(KeyEvent.KEYCODE_SPACE,
                            KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_LANGUAGE_SWITCH_PREVIOUS,
                            /* allowCaptureByFocusedWindow = */true),
                    createKeyGesture(KeyEvent.KEYCODE_SYSRQ, /* modifierState = */0,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TAKE_SCREENSHOT,
                            /* allowCaptureByFocusedWindow = */true),
                    createKeyGesture(KeyEvent.KEYCODE_F11, /* modifierState = */0,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_FULLSCREEN,
                            /* allowCaptureByFocusedWindow = */true)));

    // PC (#376): defaults the user sees but can never change. The Copilot key always opens the
    // assistant (#345, #347), Alt+Tab and the Meta key alone are stateful gestures, and the
    // accessibility shortcut must stay reachable.
    private static final List<InputGestureData> PC_FIXED_SHORTCUTS = List.of(
            createKeyGesture(KeyEvent.KEYCODE_F23, KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                    KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_ASSISTANT,
                    /* allowCaptureByFocusedWindow = */true),
            createKeyGesture(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON,
                    KeyGestureEvent.KEY_GESTURE_TYPE_RECENT_APPS_SWITCHER,
                    /* allowCaptureByFocusedWindow = */false),
            createKeyGesture(KeyEvent.KEYCODE_META_LEFT, /* modifierState = */0,
                    KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS,
                    /* allowCaptureByFocusedWindow = */false),
            createKeyGesture(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON,
                    KeyGestureEvent.KEY_GESTURE_TYPE_ACCESSIBILITY_SHORTCUT,
                    /* allowCaptureByFocusedWindow = */false),
            // The controller's Home button opens Games, the game hub. A controller button is not
            // a key the keyboard page can record, so it stays as it is.
            createKeyGesture(KeyEvent.KEYCODE_BUTTON_MODE, /* modifierState = */0,
                    KeyGestureEvent.KEY_GESTURE_TYPE_PC_OPEN_GAME_HUB,
                    /* allowCaptureByFocusedWindow = */false));

    private static final Map<InputGestureData.Trigger, InputGestureData> PC_FIXED_BY_TRIGGER =
            toTriggerMap(PC_FIXED_SHORTCUTS);

    public InputGestureManager(Context context) {
        mContext = context;
    }

    public void init(List<InputGestureData> bookmarks) {
        initSystemShortcuts();
        blockListBookmarkedTriggers(bookmarks);
    }

    private void initSystemShortcuts() {
        // Initialize all system shortcuts
        List<InputGestureData> systemShortcuts = new ArrayList<>(List.of(
                createKeyGesture(
                        KeyEvent.KEYCODE_SPACE,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_ASSISTANT,
                        /* allowCaptureByFocusedWindow = */true
                ),
                // Sequence of keys generated by the Copilot key.
                createKeyGesture(
                        KeyEvent.KEYCODE_F23,
                        KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_ASSISTANT,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_H,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_HOME,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_HOME,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_I,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_SYSTEM_SETTINGS,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_L,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LOCK_SCREEN,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_N,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_NOTIFICATION_PANEL,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_S,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TAKE_SCREENSHOT,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DEL,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_BACK,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_ESCAPE,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_BACK,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_MULTI_WINDOW_NAVIGATION,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_DESKTOP_MODE,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_BACK,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_LEFT,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SPLIT_SCREEN_NAVIGATION_RIGHT,
                        /* allowCaptureByFocusedWindow = */false
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_SLASH,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_OPEN_SHORTCUT_HELPER,
                        /* allowCaptureByFocusedWindow = */true
                ),
                createKeyGesture(
                        KeyEvent.KEYCODE_TAB,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_RECENT_APPS,
                        /* allowCaptureByFocusedWindow = */true
                )
        ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_DEL,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TRIGGER_BUG_REPORT,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_D,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_MOVE_TO_NEXT_DISPLAY,
                        /* allowCaptureByFocusedWindow = */false
                ));
        if (enableSelectToSpeakKeyGestures()) {
            systemShortcuts.add(
                    createKeyGesture(KeyEvent.KEYCODE_S,
                            KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        if (enableColorInversionKeyGestures()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_I,
                            KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        systemShortcuts.add(
                createKeyGesture(KeyEvent.KEYCODE_M,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION,
                        /* allowCaptureByFocusedWindow = */true
                ));
        if (enableTalkbackKeyGestures()) {
            systemShortcuts.add(
                    createKeyGesture(KeyEvent.KEYCODE_T,
                            KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_V,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_LEFT_BRACKET,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SNAP_LEFT_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_RIGHT_BRACKET,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SNAP_RIGHT_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_EQUALS,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAXIMIZE_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_MINUS,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_MINIMIZE_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // PC: Meta+Alt+R saves the instant replay of Games (packages/apps/PcGames).
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_R,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_PC_SAVE_REPLAY,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // PC: Meta+Shift+S selects an area of the screen to copy, read, search, save or share
        // (packages/apps/PcSmartPointer, #732). Meta+S, Meta+Ctrl+S and Meta+Alt+S are taken.
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_S,
                        KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                        KeyGestureController.KEY_GESTURE_TYPE_PC_SELECT_SCREEN_AREA,
                        /* allowCaptureByFocusedWindow = */true
                ));
        // PC: Shift+F12 shows or hides the performance overlay of Games (packages/apps/PcGames),
        // over games and Linux windows alike. No other gesture uses F12.
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_F12,
                        KeyEvent.META_SHIFT_ON,
                        KeyGestureController.KEY_GESTURE_TYPE_PC_TOGGLE_PERFORMANCE_OVERLAY,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // PC: Ctrl+Alt+Shift+L saves the logs zip into Download with beeps, for a person who
        // cannot see the screen, e.g. when the screen reader stopped speaking (#540). No Meta:
        // TalkBack takes Meta combinations as its own.
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_L,
                        KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_PC_SAVE_LOGS,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // PC: Meta+P chooses what a connected monitor shows, as on other desktop systems (#772).
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_P,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_PC_PROJECTION_MODES,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // PC: Meta+Shift+T keeps the focused desktop window on top of its desk, or stops it.
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_T,
                        KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_ALWAYS_ON_TOP_FREEFORM_WINDOW,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_3,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_4,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_5,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_6,
                        KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS,
                        /* allowCaptureByFocusedWindow = */true
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_LEFT_BRACKET,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SWITCH_TO_PREVIOUS_DESK,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_RIGHT_BRACKET,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_SWITCH_TO_NEXT_DESK,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_W,
                        KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_QUIT_FOCUSED_DESKTOP_TASK,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // Alt+F4 closes the focused window or app, like on every desktop.
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_F4,
                        KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_QUIT_FOCUSED_DESKTOP_TASK,
                        /* allowCaptureByFocusedWindow = */false
                ));
        if (mContext.getResources().getBoolean(
                com.android.internal.R.bool.config_keyboardShortcutMovesFocusedWindowToDesk)) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_LEFT_BRACKET,
                            KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_MOVE_FOCUSED_TASK_TO_PREVIOUS_DESK,
                            /* allowCaptureByFocusedWindow = */false
                    ));
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_RIGHT_BRACKET,
                            KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_MOVE_FOCUSED_TASK_TO_NEXT_DESK,
                            /* allowCaptureByFocusedWindow = */false
                    ));
        }
        if (enableQuickSettingsPanelShortcut()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_Q,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_QUICK_SETTINGS_PANEL,
                            /* allowCaptureByFocusedWindow = */true
                    ));
            // Meta+A opens quick settings too, like the Action Center on Windows.
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_A,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_QUICK_SETTINGS_PANEL,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        // Meta+V opens the clipboard history, like on Windows (SystemUI's clipboard button).
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_V,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_CLIPBOARD_HISTORY,
                        /* allowCaptureByFocusedWindow = */true
                ));
        if (enablePartialScreenshotKeyboardShortcut()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_S,
                            KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_TAKE_PARTIAL_SCREENSHOT,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        if (keyboardBacklightShortcuts()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_BRIGHTNESS_UP,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_KEYBOARD_BACKLIGHT_UP,
                            /* allowCaptureByFocusedWindow = */false
                    ));
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_KEYBOARD_BACKLIGHT_DOWN,
                            /* allowCaptureByFocusedWindow = */false
                    ));
        }
        // PC: Alt+brightness sets the keyboard backlight, as on a Chromebook, whose keyboard has no
        // backlight keys (Pixelbook, #785).
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_BRIGHTNESS_UP,
                        KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_KEYBOARD_BACKLIGHT_UP,
                        /* allowCaptureByFocusedWindow = */false
                ));
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
                        KeyEvent.META_ALT_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_KEYBOARD_BACKLIGHT_DOWN,
                        /* allowCaptureByFocusedWindow = */false
                ));
        // PC: Meta+A is quick settings (above), not contextual search. The contextual search key
        // (KEYCODE_CONTEXTUAL_SEARCH) still starts it.
        if (enableNoteTakingKeyboardShortcut() && mContext.getSystemService(
                RoleManager.class).isRoleAvailable(RoleManager.ROLE_NOTES)) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_N,
                            KeyEvent.META_META_ON | KeyEvent.META_CTRL_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_OPEN_NOTES,
                            /* allowCaptureByFocusedWindow = */true
                    ));
        }
        if (enableContextualInputTrigger()) {
            systemShortcuts.add(
                    createKeyGesture(
                            KeyEvent.KEYCODE_K,
                            KeyEvent.META_META_ON,
                            KeyGestureEvent.KEY_GESTURE_TYPE_CONTEXTUAL_INPUT,
                            /* allowCaptureByFocusedWindow = */false
                    ));
        }
        // PC: Meta+G opens the pointer actions (SystemUI's ContextualCursorLauncher: Smart pointer
        // while it is switched on, Google's Magic Pointer where the Google apps add-on brought it),
        // without the flag, which would also send the shake to contextual search.
        systemShortcuts.add(
                createKeyGesture(
                        KeyEvent.KEYCODE_G,
                        KeyEvent.META_META_ON,
                        KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_CONTEXTUAL_CURSOR,
                        /* allowCaptureByFocusedWindow= */ true));
        synchronized (mGestureLock) {
            for (InputGestureData systemShortcut : systemShortcuts) {
                mSystemShortcuts.put(systemShortcut.getTrigger(), systemShortcut);
            }
        }
    }

    void blockListBookmarkedTriggers(List<InputGestureData> bookmarks) {
        synchronized (mGestureLock) {
            for (InputGestureData bookmark : bookmarks) {
                mBlockListedTriggers.add(bookmark.getTrigger());
            }
        }
    }

    @Nullable
    public InputGestureData getInputGesture(int userId, InputGestureData.Trigger trigger) {
        synchronized (mGestureLock) {
            if (isFixedTriggerLocked(trigger)) {
                return new InputGestureData.Builder().setTrigger(trigger).setKeyGestureType(
                        KeyGestureEvent.KEY_GESTURE_TYPE_SYSTEM_RESERVED).build();
            }
            if (trigger instanceof InputGestureData.KeyTrigger keyTrigger) {
                if (KeyEvent.isModifierKey(keyTrigger.getKeycode()) ||
                        !isKeyAllowedForCustomGesture(keyTrigger.getKeycode())) {
                    return new InputGestureData.Builder().setTrigger(trigger).setKeyGestureType(
                            KeyGestureEvent.KEY_GESTURE_TYPE_SYSTEM_RESERVED).build();
                }
            }
            // PC (#376): the user's own gesture comes first, it may have taken a default. A
            // default the user turned off leaves the keys free.
            InputGestureData customGesture = getCustomGestureLocked(userId, trigger);
            if (customGesture != null) {
                return isDisabledDefault(customGesture) ? null : customGesture;
            }
            InputGestureData gestureData = mSystemShortcuts.get(trigger);
            if (gestureData != null) {
                return gestureData;
            }
            return PC_CODE_SHORTCUTS.get(trigger);
        }
    }

    @InputManager.CustomInputGestureResult
    public int addCustomInputGesture(int userId, InputGestureData newGesture) {
        synchronized (mGestureLock) {
            // PC (#376): a system shortcut's keys may be taken unless they are fixed; turning off
            // only applies to a default.
            if (isFixedTriggerLocked(newGesture.getTrigger())) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_RESERVED_GESTURE;
            }
            if (isDisabledDefault(newGesture) && !isDefaultTriggerLocked(newGesture.getTrigger())) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_OTHER;
            }
            if (newGesture.getTrigger() instanceof InputGestureData.KeyTrigger keyTrigger) {
                if (KeyEvent.isModifierKey(keyTrigger.getKeycode()) ||
                        !isKeyAllowedForCustomGesture(keyTrigger.getKeycode())) {
                    return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_RESERVED_GESTURE;
                }
            }
            if (!mCustomInputGestures.contains(userId)) {
                mCustomInputGestures.put(userId, new HashMap<>());
            }
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures.containsKey(newGesture.getTrigger())) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_ALREADY_EXISTS;
            }
            customGestures.put(newGesture.getTrigger(), newGesture);
            return InputManager.CUSTOM_INPUT_GESTURE_RESULT_SUCCESS;
        }
    }

    @InputManager.CustomInputGestureResult
    public int removeCustomInputGesture(int userId, InputGestureData data) {
        synchronized (mGestureLock) {
            if (!mCustomInputGestures.contains(userId)) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_DOES_NOT_EXIST;
            }
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            InputGestureData customGesture = customGestures.get(data.getTrigger());
            if (!Objects.equals(data, customGesture)) {
                return InputManager.CUSTOM_INPUT_GESTURE_RESULT_ERROR_DOES_NOT_EXIST;
            }
            customGestures.remove(data.getTrigger());
            if (customGestures.isEmpty()) {
                mCustomInputGestures.remove(userId);
            }
            return InputManager.CUSTOM_INPUT_GESTURE_RESULT_SUCCESS;
        }
    }

    public void removeAllCustomInputGestures(int userId, @Nullable InputGestureData.Filter filter) {
        synchronized (mGestureLock) {
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures == null) {
                return;
            }
            if (filter == null) {
                mCustomInputGestures.remove(userId);
                return;
            }
            customGestures.entrySet().removeIf(entry -> filter.matches(entry.getValue()));
            if (customGestures.isEmpty()) {
                mCustomInputGestures.remove(userId);
            }
        }
    }

    @NonNull
    public List<InputGestureData> getCustomInputGestures(int userId,
            @Nullable InputGestureData.Filter filter) {
        synchronized (mGestureLock) {
            if (!mCustomInputGestures.contains(userId)) {
                return List.of();
            }
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (filter == null) {
                return new ArrayList<>(customGestures.values());
            }
            List<InputGestureData> result = new ArrayList<>();
            for (InputGestureData customGesture : customGestures.values()) {
                if (filter.matches(customGesture)) {
                    result.add(customGesture);
                }
            }
            return result;
        }
    }

    @Nullable
    public InputGestureData getCustomGestureForKeyEvent(@UserIdInt int userId, KeyEvent event) {
        final int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return null;
        }
        synchronized (mGestureLock) {
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures == null) {
                return null;
            }
            int modifierState = event.getMetaState() & KEY_GESTURE_META_MASK;
            return customGestures.get(InputGestureData.createKeyTrigger(keyCode, modifierState));
        }
    }

    @Nullable
    public InputGestureData getCustomGestureForTouchpadGesture(@UserIdInt int userId,
            int touchpadGestureType) {
        if (touchpadGestureType == InputGestureData.TOUCHPAD_GESTURE_TYPE_UNKNOWN) {
            return null;
        }
        synchronized (mGestureLock) {
            Map<InputGestureData.Trigger, InputGestureData> customGestures =
                    mCustomInputGestures.get(userId);
            if (customGestures == null) {
                return null;
            }
            return customGestures.get(InputGestureData.createTouchpadTrigger(touchpadGestureType));
        }
    }

    @Nullable
    public InputGestureData getSystemShortcutForKeyEvent(@UserIdInt int userId, KeyEvent event) {
        final int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return null;
        }
        synchronized (mGestureLock) {
            int modifierState = event.getMetaState() & KEY_GESTURE_META_MASK;
            InputGestureData.Trigger trigger =
                    InputGestureData.createKeyTrigger(keyCode, modifierState);
            // PC (#376): keys the user took or turned off run from the custom gestures.
            if (getCustomGestureLocked(userId, trigger) != null) {
                return null;
            }
            return mSystemShortcuts.get(trigger);
        }
    }

    /**
     * PC (#376): the default shortcuts, for the keyboard shortcuts page of Settings. The editable
     * ones (system shortcuts and the ones handled in code), or the fixed ones.
     */
    @NonNull
    public List<InputGestureData> getDefaultInputGestures(boolean fixed) {
        if (fixed) {
            return PC_FIXED_SHORTCUTS;
        }
        List<InputGestureData> result = new ArrayList<>(PC_CODE_SHORTCUTS.values());
        synchronized (mGestureLock) {
            for (InputGestureData systemShortcut : mSystemShortcuts.values()) {
                if (!isFixedTriggerLocked(systemShortcut.getTrigger())) {
                    result.add(systemShortcut);
                }
            }
        }
        return result;
    }

    /** PC (#376): a custom gesture that only frees the keys of a default. */
    public static boolean isDisabledDefault(@NonNull InputGestureData gesture) {
        return gesture.getAction().keyGestureType()
                == KeyGestureEvent.KEY_GESTURE_TYPE_PC_DISABLED;
    }

    @GuardedBy("mGestureLock")
    private boolean isFixedTriggerLocked(InputGestureData.Trigger trigger) {
        return mBlockListedTriggers.contains(trigger) || PC_FIXED_BY_TRIGGER.containsKey(trigger);
    }

    @GuardedBy("mGestureLock")
    private boolean isDefaultTriggerLocked(InputGestureData.Trigger trigger) {
        return mSystemShortcuts.containsKey(trigger) || PC_CODE_SHORTCUTS.containsKey(trigger);
    }

    @GuardedBy("mGestureLock")
    @Nullable
    private InputGestureData getCustomGestureLocked(int userId, InputGestureData.Trigger trigger) {
        Map<InputGestureData.Trigger, InputGestureData> customGestures =
                mCustomInputGestures.get(userId);
        return customGestures == null ? null : customGestures.get(trigger);
    }

    private static Map<InputGestureData.Trigger, InputGestureData> toTriggerMap(
            List<InputGestureData> gestures) {
        Map<InputGestureData.Trigger, InputGestureData> map = new HashMap<>();
        for (InputGestureData gesture : gestures) {
            map.put(gesture.getTrigger(), gesture);
        }
        return map;
    }

    private static InputGestureData createKeyGesture(int keycode, int modifierState,
            int keyGestureType, boolean allowCaptureByFocusedWindow) {
        return new InputGestureData.Builder()
                .setTrigger(createKeyTrigger(keycode, modifierState))
                .setKeyGestureType(keyGestureType)
                .setAllowCaptureByFocusedWindow(allowCaptureByFocusedWindow)
                .build();
    }

    private static boolean isKeyAllowedForCustomGesture(int keyCode) {
        // Don't allow system keys that are always (or conditionally) consumed in
        // interceptKeyBeforeQueueing, to be used for custom input gesture.
        // This is to ensure the custom gestures are predictable for the user.
        // If we want to allow custom key gesture using any of these keys, move them out of
        // {@link PhoneWindowManager#inteceptKeyBeforeQueueing} or make sure these keys always
        // reach the custom input gesture handling when they have an associated modifier state.
        switch (keyCode) {
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_TV_POWER:
            case KeyEvent.KEYCODE_ENDCALL:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT:
            case KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT:
            case KeyEvent.KEYCODE_SLEEP:
            case KeyEvent.KEYCODE_SOFT_SLEEP:
            case KeyEvent.KEYCODE_WAKEUP:
            case KeyEvent.KEYCODE_MUTE:
            case KeyEvent.KEYCODE_CALL:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_STOP:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_RECORD:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_ASSIST:
            case KeyEvent.KEYCODE_VOICE_ASSIST:
            case KeyEvent.KEYCODE_WINDOW:
            case KeyEvent.KEYCODE_STEM_PRIMARY:
            case KeyEvent.KEYCODE_VIDEO_APP_1:
            case KeyEvent.KEYCODE_VIDEO_APP_2:
            case KeyEvent.KEYCODE_VIDEO_APP_3:
            case KeyEvent.KEYCODE_VIDEO_APP_4:
            case KeyEvent.KEYCODE_VIDEO_APP_5:
            case KeyEvent.KEYCODE_VIDEO_APP_6:
            case KeyEvent.KEYCODE_VIDEO_APP_7:
            case KeyEvent.KEYCODE_VIDEO_APP_8:
            case KeyEvent.KEYCODE_FEATURED_APP_1:
            case KeyEvent.KEYCODE_FEATURED_APP_2:
            case KeyEvent.KEYCODE_FEATURED_APP_3:
            case KeyEvent.KEYCODE_FEATURED_APP_4:
            case KeyEvent.KEYCODE_DEMO_APP_1:
            case KeyEvent.KEYCODE_DEMO_APP_2:
            case KeyEvent.KEYCODE_DEMO_APP_3:
            case KeyEvent.KEYCODE_DEMO_APP_4:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY:
            case KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL:
            case KeyEvent.KEYCODE_MACRO_1:
            case KeyEvent.KEYCODE_MACRO_2:
            case KeyEvent.KEYCODE_MACRO_3:
            case KeyEvent.KEYCODE_MACRO_4:
                return false;
            default:
                return true;
        }
    }

    public void dump(IndentingPrintWriter ipw) {
        ipw.println("InputGestureManager:");
        ipw.increaseIndent();
        synchronized (mGestureLock) {
            ipw.println("System Shortcuts:");
            ipw.increaseIndent();
            for (InputGestureData systemShortcut : mSystemShortcuts.values()) {
                ipw.println(systemShortcut);
            }
            ipw.decreaseIndent();
            ipw.println("Blocklisted Triggers:");
            ipw.increaseIndent();
            for (InputGestureData.Trigger blocklistedTrigger : mBlockListedTriggers) {
                ipw.println(blocklistedTrigger);
            }
            ipw.decreaseIndent();
            ipw.println("Custom Gestures:");
            ipw.increaseIndent();
            int size = mCustomInputGestures.size();
            for (int i = 0; i < size; i++) {
                Map<InputGestureData.Trigger, InputGestureData> customGestures =
                        mCustomInputGestures.valueAt(i);
                ipw.println("UserId = " + mCustomInputGestures.keyAt(i));
                ipw.increaseIndent();
                for (InputGestureData customGesture : customGestures.values()) {
                    ipw.println(customGesture);
                }
                ipw.decreaseIndent();
            }
        }
        ipw.decreaseIndent();
    }
}
