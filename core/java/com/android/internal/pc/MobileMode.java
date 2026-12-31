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
 * Mobile mode, per app or for all apps (phone mode). For the marked packages only, the process
 * sees a locked phone with the chosen device profile: {@code Build} fields, system properties,
 * features and the SELinux mode read through the Java API. The system and the unmarked apps keep
 * seeing the real PC.
 *
 * <p>The switch lives in {@link Settings.Secure} ({@code pc_device_profile_*}), travels to every
 * app process in the core settings bundle, and is applied once, when the process binds. To change
 * the profile or the switch, force-stop the marked apps (see {@link MobileModeController}).
 *
 * @hide
 */
public final class MobileMode {
    private static final String TAG = "PcMobileMode";

    /**
     * Play Store, Play Services and the Services Framework (the same names in microG: FakeStore,
     * GmsCore, GsfProxy). Always marked with "selected apps", never with "all apps".
     */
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
            @Nullable String primaryCpuAbi, @Nullable Bundle coreSettings) {
        try {
            if (Process.myUid() < Process.FIRST_APPLICATION_UID
                    || !isMarked(packageName, isSystemApp, coreSettings)) {
                return;
            }
            final String profileId = coreSettings.getString(Settings.Secure.PC_DEVICE_PROFILE_ID);
            final DeviceProfile profile = DeviceProfileEdit.apply(
                    new DeviceProfileProvider().find(profileId),
                    coreSettings.getString(Settings.Secure.PC_DEVICE_PROFILE_EDITS));
            install(MobileModePlan.create(profile,
                    isArmAbiTarget(packageName, primaryCpuAbi, coreSettings)));
            if (isGpuTarget(packageName, coreSettings)) {
                PhoneHardware.applyGpu(profile);
            }
        } catch (Throwable t) {
            Slog.e(TAG, "Mobile mode failed for " + packageName + "; the app keeps the real PC", t);
        }
    }

    /**
     * Whether the mode is on in these core settings and the package is marked. With "selected
     * apps", the default packages and the user's list. With "all apps" (phone mode), every app
     * but the system apps (the desktop, Launcher, SystemUI, our Pc apps), the default packages
     * and the user's exclusions. Used by the app process (Java side) and by the activity manager
     * when it starts the process (native side), so both always agree.
     */
    public static boolean isMarked(@NonNull String packageName, boolean isSystemApp,
            @Nullable Bundle coreSettings) {
        if (coreSettings == null
                || coreSettings.getInt(Settings.Secure.PC_DEVICE_PROFILE_ENABLED, 0) == 0) {
            return false;
        }
        if (coreSettings.getInt(Settings.Secure.PC_DEVICE_PROFILE_ALL_APPS, 0) != 0) {
            return isAllAppsTarget(packageName, isSystemApp,
                    coreSettings.getString(Settings.Secure.PC_DEVICE_PROFILE_EXCLUDED));
        }
        return isTarget(packageName,
                coreSettings.getString(Settings.Secure.PC_DEVICE_PROFILE_PACKAGES));
    }

    /** "Selected apps": whether the package is in the default list or in the user's list. */
    public static boolean isTarget(@NonNull String packageName, @Nullable String extraPackages) {
        return DEFAULT_PACKAGES.contains(packageName) || isListed(packageName, extraPackages);
    }

    /**
     * "All apps": whether the package gets the device. The Play packages keep the real PC here,
     * so the Play Store still offers the desktop apps and the Play services answer for this PC.
     */
    public static boolean isAllAppsTarget(@NonNull String packageName, boolean isSystemApp,
            @Nullable String excludedPackages) {
        return !isSystemApp && !DEFAULT_PACKAGES.contains(packageName)
                && !isListed(packageName, excludedPackages);
    }

    /**
     * Whether the package is marked and also sees an ARM processor. Used by the activity manager
     * when it starts the process, for the native side of the processor (the zygote's
     * {@code /proc/cpuinfo} view), so it always agrees with {@link #bind}.
     */
    public static boolean isArmMarked(@NonNull String packageName, boolean isSystemApp,
            @Nullable String primaryCpuAbi, @Nullable Bundle coreSettings) {
        return isMarked(packageName, isSystemApp, coreSettings)
                && isArmAbiTarget(packageName, primaryCpuAbi, coreSettings);
    }

    /**
     * Whether the package manager installed the app with x86 native code ({@code
     * ApplicationInfo.primaryCpuAbi} x86 or x86_64). Such an app never gets the ARM processor
     * (#606): native loaders that unpack or look up libraries by {@code Build.SUPPORTED_ABIS[0]}
     * (Facebook's SoLoader in React Native apps such as Discord, ReLinker) would look in
     * {@code lib/arm64-v8a}, which the x86_64 split does not have, and the app crashes at start
     * with "couldn't find DSO to load". An app without native code (null) or with ARM code still
     * gets it.
     */
    public static boolean isX86NativeApp(@Nullable String primaryCpuAbi) {
        return primaryCpuAbi != null && primaryCpuAbi.startsWith("x86");
    }

    /**
     * Whether a marked package also sees an ARM processor (ABI lists and SoC of {@code Build},
     * the {@code ro.*.cpu.abi*} and SoC properties of the Java API, the ARM {@code /proc/cpuinfo}).
     * The apps on the ARM list do, and with "all apps" every marked app when
     * {@code pc_device_profile_arm_abi_all} is on. The Play packages never do: they pick native
     * code by the ABI list in their own process and serve every other app. Nor do the apps
     * installed with x86 native code ({@link #isX86NativeApp}).
     */
    private static boolean isArmAbiTarget(@NonNull String packageName,
            @Nullable String primaryCpuAbi, @NonNull Bundle coreSettings) {
        return !isX86NativeApp(primaryCpuAbi) && isHardwareTarget(packageName, coreSettings,
                Settings.Secure.PC_DEVICE_PROFILE_ARM_ABI_PACKAGES,
                Settings.Secure.PC_DEVICE_PROFILE_ARM_ABI_ALL);
    }

    /**
     * Whether a marked package also sees a phone GPU (#636): the GL and Vulkan identity of
     * {@link PhoneHardware}. Same rule as the ARM processor, with its own list and switch.
     */
    private static boolean isGpuTarget(@NonNull String packageName,
            @NonNull Bundle coreSettings) {
        return isHardwareTarget(packageName, coreSettings,
                Settings.Secure.PC_DEVICE_PROFILE_GPU_PACKAGES,
                Settings.Secure.PC_DEVICE_PROFILE_GPU_ALL);
    }

    // A hardware option of a marked package: on its list, or every marked app with "all apps" and
    // the option's switch on. Never the Play packages.
    private static boolean isHardwareTarget(@NonNull String packageName,
            @NonNull Bundle coreSettings, @NonNull String listKey, @NonNull String allKey) {
        if (DEFAULT_PACKAGES.contains(packageName)) {
            return false;
        }
        final boolean allApps =
                coreSettings.getInt(Settings.Secure.PC_DEVICE_PROFILE_ALL_APPS, 0) != 0
                        && coreSettings.getInt(allKey, 0) != 0;
        return allApps || isListed(packageName, coreSettings.getString(listKey));
    }

    private static boolean isListed(String packageName, @Nullable String packages) {
        return !TextUtils.isEmpty(packages)
                && Arrays.stream(packages.split(","))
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
