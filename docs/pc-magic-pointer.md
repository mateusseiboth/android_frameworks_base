# Google's Magic Pointer in SystemUI

LineageOS for PCs. The Gemini add-on (device/pc/pc_x86_64, `make_addon.py gemini`) ships Google's Magic Pointer
(`com.google.android.desktop.gpointer.app`, "gPointer", from the Googlebook image). SystemUI gives it the two
things the Googlebook's SystemUI gives it: a launch and a status service. Without the add-on neither does anything.

## Launch

`contextualcursor/domain/interactor/ContextualCursorLauncher` opens the pointer actions for a pointer shake, Meta+G
and the Magic Pointer chip. Google's Magic Pointer goes first when a system app answers its action, Smart pointer
(microG edition) after it. The intent is the one `ContextualCursorInteractorGoogle` sends on the Googlebook:

| | |
| --- | --- |
| action | `com.google.android.desktop.gpointer.app.main.LAUNCH_MAGIC_POINTER` (activity-alias `MainActivityGateway`) |
| package | `com.google.android.desktop.gpointer.app`, resolved with `MATCH_SYSTEM_ONLY` |
| `extra_entry_point` | String: `CURSOR_SHAKE`, `KEYBOARD_SHORTCUT` or `STATUS_BAR_ICON` (`ContextualCursorEntryPoint`) |
| `extra_display_id` | int, the display of the cursor |
| `extra_cursor_x`, `extra_cursor_y` | float, the cursor on that display (0 when it has none) |
| flags | `FLAG_ACTIVITY_NEW_TASK`, `FLAG_ACTIVITY_CLEAR_TASK`; launch display = the cursor's display |

Magic Pointer reads the position only for `CURSOR_SHAKE`, `KEYBOARD_SHORTCUT` and `HID_EVENT`.

`ContextualCursorInteractor` listens to the pointer shake while the person is in and either pointer wants it:
Smart pointer with `pc_smart_pointer_enabled` and `pc_smart_pointer_shake` on, or Magic Pointer installed for the
current user (system app, Google-signed, the same check as the status service, read again when the package changes)
with its own `use_contextual_cursor` on (default on). So the Google apps edition opens Magic Pointer on a shake
without the Smart pointer switch.

A shake over a game that fills its display does nothing (`MaximizedGameDetector`, the Googlebook's rule): a visible
task on the cursor's display that is fullscreen, or freeform with the display's stable bounds (minus the status and
navigation bars), whose app has `android:appCategory="game"` or `android:isGame`. Meta+G and the chip still open.

## Status service and chip

Magic Pointer binds to `com.android.systemui/com.google.android.systemui.contextualcursor.ui.app.ContextualCursorService`
by that explicit name (`ContextualCursorClientImpl` in the APK, plain `bindService`, `BIND_AUTO_CREATE`) and calls
`updateAppStatus(int)`. The AIDL is under `packages/SystemUI/src/com/google/android/systemui/contextualcursor/aidl/`,
rebuilt from the APK's Stub and Proxy, so the descriptor and transaction code match:

```aidl
package com.google.android.systemui.contextualcursor.aidl;

oneway interface IContextualCursorService {
    void updateAppStatus(int status);        // transaction 1 (FIRST_CALL_TRANSACTION), FLAG_ONEWAY
}

@Backing(type="int")
enum IAppStatus { UNKNOWN = 0, INACTIVE = 1, WITH_DRAFT = 2, ACTIVE = 3, }
```

- Manifest: the service is exported and `singleUser` (the Magic Pointer of any user reaches the SystemUI that draws
  the status bar) and needs `com.google.android.systemui.contextualcursor.BIND_STATUS_SERVICE`, declared by SystemUI
  as `signature|privileged`, as on the Googlebook. The permission is SystemUI's, not the platform's, so priv-apps
  need no allowlist entry for it.
- Caller check (`ContextualCursorCallerVerifier`): a status counts only from a uid holding
  `com.google.android.desktop.gpointer.app` signed with Google's certificate (SHA-256
  `1333EA8C324F6005ECCAE8CA291FE3386185E01519E9D20C20120ADADB5CEC7B`), as packages/apps/PcDisplayCapture does.
- `ContextualCursorStatusRepository` keeps the last status per user; it is cleared when every client unbinds.
- `statusbar/chips/contextualcursor/ui/viewmodel/ContextualCursorChipViewModel` turns the current user's status into an ongoing
  activity chip, ranked after the call chip: `ACTIVE` shows "Magic Pointer" in accent colors, `WITH_DRAFT` shows
  "Draft"; other values hide it. A click opens Magic Pointer again with `STATUS_BAR_ICON`.
