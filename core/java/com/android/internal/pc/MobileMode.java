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
import android.content.pm.FeatureInfo;
import android.os.Bundle;
import android.os.Process;
import android.os.SELinux;
import android.os.SystemProperties;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Mobile mode, per app. For the marked packages only, the process sees a locked phone with the
 * chosen device profile: {@code Build} fields, system properties, features and the SELinux mode
 * read through the Java API. The system and the unmarked apps keep seeing the real PC.
 *
 * <p>The switch lives in {@link Settings.Secure} ({@code pc_device_profile_*}), travels to every
 * app process in the core settings bundle, and is applied once, when the process binds. To change
 * the profile or the switch, force-stop the marked apps (see {@link MobileModeController}).
 *
 * @hide
 */
public final class MobileMode {
    private static final String TAG = "PcMobileMode";

    /** Marked by default: Play Store, Play Services and the Services Framework. */
    public static final List<String> DEFAULT_PACKAGES = Arrays.asList(
            "com.android.vending", "com.google.android.gms", "com.google.android.gsf");

    private static volatile MobileModePlan sActive;

    private MobileMode() {}

    /** True when this process is a marked app running with the mobile mode applied. */
    public static boolean isActive() {
        return sActive != null;
    }

    /**
     * Called by {@code ActivityThread} when an app process binds, before app code runs. Reads the
     * switch from the core settings and, if this package is marked, applies the plan. Never
     * throws: a bug here must not stop an app from starting.
     */
    public static void bind(@NonNull String packageName, boolean isSystemApp,
            @Nullable Bundle coreSettings) {
        try {
            if (Process.myUid() < Process.FIRST_APPLICATION_UID
                    || !isMarked(packageName, isSystemApp, coreSettings)) {
                return;
            }
            final String profileId = coreSettings.getString(Settings.Secure.PC_DEVICE_PROFILE_ID);
            install(MobileModePlan.create(new DeviceProfileProvider().find(profileId)));
        } catch (Throwable t) {
            Slog.e(TAG, "Mobile mode failed for " + packageName + "; the app keeps the real PC", t);
        }
    }

    /**
     * Whether the mode is on in these core settings and the package is marked: listed, or any
     * non-system app when the "all apps" option is on (system apps, which include the desktop, are
     * never caught by it; the three default packages are marked either way). Used by the app
     * process (Java side) and by the activity manager when it starts the process (native side).
     */
    public static boolean isMarked(@NonNull String packageName, boolean isSystemApp,
            @Nullable Bundle coreSettings) {
        if (coreSettings == null
                || coreSettings.getInt(Settings.Secure.PC_DEVICE_PROFILE_ENABLED, 0) == 0) {
            return false;
        }
        if (!isSystemApp
                && coreSettings.getInt(Settings.Secure.PC_DEVICE_PROFILE_ALL_APPS, 0) != 0) {
            return true;
        }
        return isTarget(packageName,
                coreSettings.getString(Settings.Secure.PC_DEVICE_PROFILE_PACKAGES));
    }

    /** Whether the package is in the default list or in the user's extra list. */
    public static boolean isTarget(@NonNull String packageName, @Nullable String extraPackages) {
        if (DEFAULT_PACKAGES.contains(packageName)) {
            return true;
        }
        return !TextUtils.isEmpty(extraPackages)
                && Arrays.asList(extraPackages.split(",")).stream()
                        .anyMatch(item -> item.trim().equals(packageName));
    }

    private static void install(MobileModePlan plan) {
        sActive = plan;
        SystemProperties.setOverrides(plan.getProps());
        BuildSpoofer.apply(plan.getProps());
        SELinux.setMaskedAsEnforcing(true);
    }

    /**
     * The answer of {@code hasSystemFeature} for a marked app, or null when this process has no
     * opinion (every process but the marked ones) and the real answer applies.
     */
    @Nullable
    public static Boolean overrideFeature(@NonNull String name, int version) {
        final MobileModePlan plan = sActive;
        if (plan == null) {
            return null;
        }
        if (plan.getHiddenFeatures().contains(name)) {
            return Boolean.FALSE;
        }
        return plan.getAddedFeatures().contains(name) ? Boolean.valueOf(version <= 0) : null;
    }

    /** The feature list of {@code getSystemAvailableFeatures} for a marked app. */
    @NonNull
    public static FeatureInfo[] filterFeatures(@Nullable FeatureInfo[] real) {
        final MobileModePlan plan = sActive;
        if (plan == null || real == null) {
            return real;
        }
        final List<FeatureInfo> out = new ArrayList<>();
        final List<String> missing = new ArrayList<>(plan.getAddedFeatures());
        for (FeatureInfo info : real) {
            missing.remove(info.name);
            if (info.name == null || !plan.getHiddenFeatures().contains(info.name)) {
                out.add(info);
            }
        }
        for (String name : missing) {
            final FeatureInfo info = new FeatureInfo();
            info.name = name;
            out.add(info);
        }
        return out.toArray(new FeatureInfo[0]);
    }
}
