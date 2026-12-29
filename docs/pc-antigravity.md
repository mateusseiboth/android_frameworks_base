# Google Antigravity terminal intents go to PcTerminal

LineageOS for PCs. Google Antigravity (`com.google.android.apps.antigravity`) opens its Linux terminal through
the AOSP terminal contract:

- a VIEW of `android-terminal://start`, with `setup_terminal.sh` (the SSH public key and port) in the ClipData;
- the `com.android.virtualization.terminal.action.SHARE_DIRECTORY` action;
- both with `setPackage("com.android.virtualization.terminal")`, after it checks
  `getApplicationInfo("com.android.virtualization.terminal").enabled`.

On our image that app (VmTerminalApp, in `com.android.virt`) ships with `android:enabled="false"` and does not
handle either intent. PcTerminal (`org.lineageos.pcterminal`) serves the contract instead: its
`AntigravityActivity` declares both intents and its `AntigravityProvider` takes the
`com.android.virtualization.terminal.provider` authority (PcTerminal PR #5). The provider resolves by authority
alone; the two intents and the enabled check need the platform. The owner's decision on PR #5: "não tem
problema redirecionar no framework".

## What the package manager does

`services/core/java/com/android/server/pm/PcAntigravityRedirect.java` holds the redirect table:

| From package | Action | Data | To package |
| --- | --- | --- | --- |
| `com.android.virtualization.terminal` | `android.intent.action.VIEW` | scheme `android-terminal` | `org.lineageos.pcterminal` |
| `com.android.virtualization.terminal` | `com.android.virtualization.terminal.action.SHARE_DIRECTORY` | any | `org.lineageos.pcterminal` |

`ComputerEngine` calls it in two places:

- `queryIntentActivitiesInternal` (the full overload, under `resolveIntent`, `startActivity`,
  `queryIntentActivities` and `resolveActivity`): when the intent has no component, names a package and matches
  a row, and the caller is Antigravity, a copy with the package set to PcTerminal is resolved first. If PcTerminal
  answers it, that result is returned; otherwise the original intent goes on unchanged. The copy is resolved
  with the system uid, because PcTerminal is not in Antigravity's package visibility. `ActivityTaskSupervisor`
  then stores PcTerminal's component in the intent, so the launch, URI grants and ClipData go to PcTerminal.
- `getApplicationInfo` (the `IPackageManager` entry): when Antigravity asks for
  `com.android.virtualization.terminal` and the answer says disabled, its copy says enabled, but only while
  PcTerminal resolves every row of the table (probe intents, system uid, enabled components only).

Nothing else changes: other callers, other intents, an intent with a component, and every other app keep the
normal resolution. VmTerminalApp is never enabled, and when the person turns on the Linux development environment
in Developer options it works as before. Antigravity's intents still go to PcTerminal then, since PcTerminal also
owns the provider authority Antigravity talks to. `getPackageInfo(...).applicationInfo.enabled` and
`getApplicationEnabledSetting` are not changed, because Antigravity does not use them.

## Who counts as Antigravity

The caller uid's package must be `com.google.android.apps.antigravity` and its signing details must contain the
certificate with SHA-256 `618fbe3ba053b7bc58d8b0e9899af7074af6f8a4005b4980d91d8ea842813215` (Google's APK
signing key for Antigravity, the digest PcTerminal's activity and provider check with `hasSigningCertificate`).
`SigningDetails.hasSha256Certificate` also accepts it from the rotation history. A sideloaded app with the same
package name and another key gets the normal resolution, that is no terminal.

## What else is needed

- PcTerminal with PR #5 merged: `AntigravityActivity` keeps the action and data in the table, exported, enabled.
- Antigravity must see `com.android.virtualization.terminal` for `getApplicationInfo` (its own `<queries>`, as on
  a Pixel). The provider call resolves PcTerminal's authority under package visibility, which this change does not
  touch; check it on a device (`dumpsys package queries`) if `getVmStatus` gets no answer.
