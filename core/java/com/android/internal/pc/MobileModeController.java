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
import android.os.RemoteException;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.LinkedHashSet;
import java.util.List;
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

    /** Whether every non-system app gets the device, without being listed. */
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

    /** The extra packages the user marked, without the default ones. */
    @NonNull
    public Set<String> getExtraPackages() {
        final Set<String> out = new LinkedHashSet<>();
        final String raw = Settings.Secure.getStringForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_PACKAGES, mUserId);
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
     * Turns the "all apps" option on or off. Only the listed apps are restarted: the others pick
     * the change up the next time they start.
     */
    public void setAllApps(boolean allApps) {
        putInt(Settings.Secure.PC_DEVICE_PROFILE_ALL_APPS, allApps ? 1 : 0);
        applyChange();
    }

    /** Chooses the profile (null or empty clears it) and restarts the marked apps. */
    public void setProfile(@Nullable String profileId) {
        Settings.Secure.putStringForUser(resolver(), Settings.Secure.PC_DEVICE_PROFILE_ID,
                profileId, mUserId);
        applyChange();
    }

    /** Replaces the extra marked packages and restarts the marked apps. */
    public void setExtraPackages(@NonNull Set<String> packages) {
        final Set<String> previous = getExtraPackages();
        Settings.Secure.putStringForUser(resolver(), Settings.Secure.PC_DEVICE_PROFILE_PACKAGES,
                TextUtils.join(",", packages), mUserId);
        applyChange(previous);
    }

    // The generation moves on every change, so caches and observers see a new value even when
    // the user picks the same profile again. The apps read the switch only when they start,
    // hence the force-stop.
    private void applyChange() {
        applyChange(new LinkedHashSet<>());
    }

    // Packages that left the list are stopped too, so they drop the profile they were running.
    private void applyChange(Set<String> alsoStop) {
        putInt(Settings.Secure.PC_DEVICE_PROFILE_GENERATION, readGeneration() + 1);
        forceStopTargets(alsoStop);
    }

    private int readGeneration() {
        return Settings.Secure.getIntForUser(resolver(),
                Settings.Secure.PC_DEVICE_PROFILE_GENERATION, 0, mUserId);
    }

    private void forceStopTargets(Set<String> alsoStop) {
        final Set<String> targets = new LinkedHashSet<>(MobileMode.DEFAULT_PACKAGES);
        targets.addAll(getExtraPackages());
        targets.addAll(alsoStop);
        for (String pkg : targets) {
            forceStop(pkg);
        }
    }

    private void forceStop(String pkg) {
        try {
            ActivityManager.getService().forceStopPackage(pkg, mUserId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private void putInt(String key, int value) {
        Settings.Secure.putIntForUser(resolver(), key, value, mUserId);
    }

    private ContentResolver resolver() {
        return mContext.getContentResolver();
    }
}
