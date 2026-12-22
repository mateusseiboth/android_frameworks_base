/*
 * Copyright (C) 2026 The LineageOS for PCs Project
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
package com.android.internal.pc;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.RemoteException;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Entry point for the UI (Settings screen, quick settings tile). Writes the
 * {@code pc_device_profile_*} keys of the current user and force-stops the marked apps so the
 * change takes effect without a reboot. Needs {@code WRITE_SECURE_SETTINGS} and
 * {@code FORCE_STOP_PACKAGES}: system apps only.
 *
 * @hide
 */
public final class MobileModeController {
    private final Context mContext;
    private final int mUserId;

    public MobileModeController(@NonNull Context context) {
        mContext = context;
        mUserId = UserHandle.myUserId();
    }

    public boolean isEnabled() {
        return Settings.Secure.getIntForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_ENABLED, 0, mUserId) != 0;
    }

    /**
     * Whether the mode is "all apps" (phone mode): every non-system app gets the device, except
     * the excluded ones. False = "selected apps".
     */
    public boolean isAllApps() {
        return Settings.Secure.getIntForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_ALL_APPS, 0, mUserId) != 0;
    }

    /** The id of the chosen profile, or null when none. */
    @Nullable
    public String getProfileId() {
        return Settings.Secure.getStringForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_ID, mUserId);
    }

    /** The extra packages the user marked, without the default ones ("selected apps"). */
    @NonNull
    public Set<String> getExtraPackages() {
        return readPackages(Settings.Secure.PC_DEVICE_PROFILE_PACKAGES);
    }

    /**
     * The packages the user keeps on the real PC with "all apps", besides the system apps and the
     * default packages, which are never marked in that mode.
     */
    @NonNull
    public Set<String> getExcludedPackages() {
        return readPackages(Settings.Secure.PC_DEVICE_PROFILE_EXCLUDED);
    }

    /**
     * The packages that also see an ARM processor. Applies only while the package gets the
     * device; the Play packages never get it.
     */
    @NonNull
    public Set<String> getArmAbiPackages() {
        return readPackages(Settings.Secure.PC_DEVICE_PROFILE_ARM_ABI_PACKAGES);
    }

    /**
     * Whether the package gets the device with the current mode and lists, whether the switch is
     * on or off.
     */
    public boolean isTarget(@NonNull String packageName, boolean isSystemApp) {
        if (isAllApps()) {
            return MobileMode.isAllAppsTarget(packageName, isSystemApp,
                    Settings.Secure.getStringForUser(resolver(),
                            Settings.Secure.PC_DEVICE_PROFILE_EXCLUDED, mUserId));
        }
        return MobileMode.isTarget(packageName, Settings.Secure.getStringForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_PACKAGES, mUserId));
    }

    @NonNull
    private Set<String> readPackages(String key) {
        final Set<String> out = new LinkedHashSet<>();
        final String raw = Settings.Secure.getStringForUser(resolver(), key, mUserId);
        if (TextUtils.isEmpty(raw)) {
            return out;
        }
        for (String item : raw.split(",")) {
            if (!item.trim().isEmpty()) {
                out.add(item.trim());
            }
        }
        return out;
    }

    /** All the profiles installed in the system, for the list on screen. */
    @NonNull
    public List<DeviceProfile> listProfiles() {
        return new DeviceProfileProvider().list();
    }

    /** Turns the mode on or off and restarts the marked apps. */
    public void setEnabled(boolean enabled) {
        putInt(Settings.Secure.PC_DEVICE_PROFILE_ENABLED, enabled ? 1 : 0);
        applyChange();
    }

    /**
     * Switches between "selected apps" and "all apps". Only the selected apps and the default
     * packages are restarted; every other app picks the change up the next time it starts, so
     * the switch never closes all the open apps. Turning "all apps" on also excludes the
     * launchers the user installed, so the home screen keeps the PC.
     */
    public void setAllApps(boolean allApps) {
        final Set<String> previous = currentTargets();
        if (allApps) {
            final Set<String> excluded = getExcludedPackages();
            excluded.addAll(listUserLaunchers());
            putPackages(Settings.Secure.PC_DEVICE_PROFILE_EXCLUDED, excluded);
        }
        putInt(Settings.Secure.PC_DEVICE_PROFILE_ALL_APPS, allApps ? 1 : 0);
        applyChange(previous);
    }

    /**
     * Chooses the profile (null or empty clears it) and restarts the marked apps. Choosing
     * another profile drops the edits of the previous one.
     */
    public void setProfile(@Nullable String profileId) {
        if (!TextUtils.equals(profileId, getProfileId())) {
            putEdits(null);
        }
        Settings.Secure.putStringForUser(resolver(), Settings.Secure.PC_DEVICE_PROFILE_ID,
                profileId, mUserId);
        applyChange();
    }

    /** The chosen profile as shipped, without the user's edits; null with "This PC". */
    @Nullable
    public DeviceProfile getReadyProfile() {
        return new DeviceProfileProvider().find(getProfileId());
    }

    /** The user's edits of the chosen profile that apply, field to value; empty when none. */
    @NonNull
    public Map<String, String> getEdits() {
        return DeviceProfileEdit.read(getReadyProfile(), Settings.Secure.getStringForUser(
                resolver(), Settings.Secure.PC_DEVICE_PROFILE_EDITS, mUserId));
    }

    /**
     * Sets one field of the chosen profile and restarts the marked apps. The value is checked
     * first: on any error nothing is written, the previous values stay, and the error of
     * {@link DeviceProfileEdit#check} is returned. The value of the shipped profile removes the
     * edit of that field.
     *
     * @return {@link DeviceProfileEdit#VALID} when saved
     */
    public int setEdit(@NonNull String key, @NonNull String value) {
        final DeviceProfile ready = getReadyProfile();
        if (ready == null || !DeviceProfileEdit.listFields(ready).contains(key)) {
            return DeviceProfileEdit.ERROR_FIELD;
        }
        final int result = DeviceProfileEdit.check(key, value);
        if (result != DeviceProfileEdit.VALID) {
            return result;
        }
        final Map<String, String> edits = new LinkedHashMap<>(getEdits());
        edits.put(key, value.trim());
        putEdits(DeviceProfileEdit.write(ready, edits));
        applyChange();
        return DeviceProfileEdit.VALID;
    }

    /** Drops every edit, back to the chosen profile as shipped, and restarts the marked apps. */
    public void resetEdits() {
        putEdits(null);
        applyChange();
    }

    /** Replaces the extra marked packages and restarts the marked apps. */
    public void setExtraPackages(@NonNull Set<String> packages) {
        final Set<String> previous = getExtraPackages();
        putPackages(Settings.Secure.PC_DEVICE_PROFILE_PACKAGES, packages);
        applyChange(previous);
    }

    /**
     * Replaces the packages excluded from "all apps". Only the packages that moved in or out of
     * the list are restarted.
     */
    public void setExcludedPackages(@NonNull Set<String> packages) {
        final Set<String> changed = changedBetween(getExcludedPackages(), packages);
        putPackages(Settings.Secure.PC_DEVICE_PROFILE_EXCLUDED, packages);
        applyChange(changed);
    }

    /**
     * Replaces the packages that also see an ARM processor. Only the packages that moved in or
     * out of the list are restarted.
     */
    public void setArmAbiPackages(@NonNull Set<String> packages) {
        final Set<String> changed = changedBetween(getArmAbiPackages(), packages);
        putPackages(Settings.Secure.PC_DEVICE_PROFILE_ARM_ABI_PACKAGES, packages);
        putInt(Settings.Secure.PC_DEVICE_PROFILE_GENERATION, readGeneration() + 1);
        for (String pkg : changed) {
            forceStop(pkg);
        }
    }

    // The packages in one list and not in the other.
    private static Set<String> changedBetween(Set<String> previous, Set<String> next) {
        final Set<String> changed = new LinkedHashSet<>(previous);
        changed.addAll(next);
        changed.removeIf(pkg -> previous.contains(pkg) && next.contains(pkg));
        return changed;
    }

    // The generation moves on every change, so caches and observers see a new value even when
    // the user picks the same profile again. The apps read the switch only when they start,
    // hence the force-stop.
    private void applyChange() {
        applyChange(new LinkedHashSet<>());
    }

    // Packages that left the list are stopped too, so they drop the profile they were running.
    // With "all apps" nothing else is stopped: the apps change the next time they start.
    private void applyChange(Set<String> alsoStop) {
        putInt(Settings.Secure.PC_DEVICE_PROFILE_GENERATION, readGeneration() + 1);
        forceStopTargets(alsoStop);
    }

    private int readGeneration() {
        return Settings.Secure.getIntForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_GENERATION, 0, mUserId);
    }

    private void forceStopTargets(Set<String> alsoStop) {
        final Set<String> targets = currentTargets();
        targets.addAll(alsoStop);
        for (String pkg : targets) {
            forceStop(pkg);
        }
    }

    // The apps a change of the switch or the profile restarts: the listed ones with "selected
    // apps", none with "all apps".
    private Set<String> currentTargets() {
        final Set<String> targets = new LinkedHashSet<>();
        if (isAllApps()) {
            return targets;
        }
        targets.addAll(MobileMode.DEFAULT_PACKAGES);
        targets.addAll(getExtraPackages());
        return targets;
    }

    // Home screen apps the user installed. The system launcher is a system app and never marked.
    private Set<String> listUserLaunchers() {
        final Set<String> out = new LinkedHashSet<>();
        final Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo info : mContext.getPackageManager().queryIntentActivities(home, 0)) {
            if ((info.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                out.add(info.activityInfo.packageName);
            }
        }
        return out;
    }

    private void forceStop(String pkg) {
        try {
            ActivityManager.getService().forceStopPackage(pkg, mUserId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void putEdits(@Nullable String edits) {
        Settings.Secure.putStringForUser(resolver(), Settings.Secure.PC_DEVICE_PROFILE_EDITS,
                edits, mUserId);
    }

    private void putPackages(String key, Set<String> packages) {
        Settings.Secure.putStringForUser(resolver(), key, TextUtils.join(",", packages), mUserId);
    }

    private void putInt(String key, int value) {
        Settings.Secure.putIntForUser(resolver(), key, value, mUserId);
    }

    private ContentResolver resolver() {
        return mContext.getContentResolver();
    }
}
