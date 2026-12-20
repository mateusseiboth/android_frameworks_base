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
import android.os.SystemProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one marked app process will see: the system properties it reads, and the features it
 * hides or gains. Built once, at process start, from the chosen {@link DeviceProfile} (which may
 * be null) plus the parts that do not depend on the profile (verified boot, release-keys).
 *
 * <p>Honest scope: this makes the build look like a locked, release-signed phone to the app.
 * It does not and cannot produce hardware attestation (Play Integrity DEVICE and STRONG).
 *
 * @hide
 */
public final class MobileModePlan {
    private static final String TEST_KEYS = "test-keys";
    private static final String RELEASE_KEYS = "release-keys";

    /** Hidden from a marked app that has a phone profile. */
    private static final List<String> DEFAULT_HIDDEN_FEATURES = Arrays.asList(
            "android.hardware.type.pc",
            "android.software.freeform_window_management",
            "com.google.desktop.gms");

    /** Props that a safe, locked phone has and this PC does not. Same for every profile. */
    private static final String[][] SAFE_BOOT_STATE = {
        {"ro.boot.verifiedbootstate", "green"},
        {"ro.boot.flash.locked", "1"},
        {"ro.boot.vbmeta.device_state", "locked"},
        {"ro.boot.veritymode", "enforcing"},
        {"ro.boot.selinux", "enforcing"},
        {"ro.build.type", "user"},
        {"ro.build.tags", RELEASE_KEYS},
    };

    /** Profile key to the system property it fills. The partition variants are added below. */
    private static final String[][] PROFILE_TO_PROP = {
        {"Build.ID", "ro.build.id"},
        {"Build.DISPLAY", "ro.build.display.id"},
        {"Build.HARDWARE", "ro.hardware"},
        {"Build.BOOTLOADER", "ro.bootloader"},
        {"Build.SECURITY_PATCH", "ro.build.version.security_patch"},
        // Play Integrity and the GMS read the vendor patch level too.
        {"Build.SECURITY_PATCH", "ro.vendor.build.security_patch"},
    };

    /** Profile key to the {@code ro.product.<partition>.<field>} suffix. */
    private static final String[][] PROFILE_TO_PRODUCT_FIELD = {
        {"Build.BRAND", "brand"},
        {"Build.DEVICE", "device"},
        {"Build.MANUFACTURER", "manufacturer"},
        {"Build.MODEL", "model"},
        {"Build.PRODUCT", "name"},
    };

    private static final String[] PARTITIONS =
            {"system", "vendor", "odm", "product", "system_ext", "bootimage"};

    /** Props whose real value on this PC says test-keys or userdebug. */
    private static final String[] FINGERPRINT_LIKE = {
        "ro.build.fingerprint", "ro.build.display.id", "ro.build.description",
        "ro.system.build.fingerprint", "ro.vendor.build.fingerprint",
        "ro.product.build.fingerprint", "ro.odm.build.fingerprint",
        "ro.system_ext.build.fingerprint", "ro.bootimage.build.fingerprint",
    };

    /**
     * The ABI lists of an ARM phone, for the apps on the ARM list. Same order as a real arm64
     * phone that still runs 32-bit apps.
     */
    private static final String ARM_ABI = "arm64-v8a";
    private static final String ARM_ABI_LIST_64 = "arm64-v8a";
    private static final String ARM_ABI_LIST_32 = "armeabi-v7a,armeabi";

    /** {@code ro.product.cpu.<suffix>} to its ARM value. */
    private static final String[][] ARM_ABI_LISTS = {
        {"abilist", ARM_ABI_LIST_64 + "," + ARM_ABI_LIST_32},
        {"abilist32", ARM_ABI_LIST_32},
        {"abilist64", ARM_ABI_LIST_64},
    };

    /** Partitions that may carry their own {@code ro.<partition>.product.cpu.abilist*}. */
    private static final String[] ABI_PARTITIONS =
            {"system", "vendor", "odm", "product", "system_ext"};

    private final Map<String, String> mProps;
    private final Set<String> mHiddenFeatures;
    private final List<String> mAddedFeatures;

    private MobileModePlan(Map<String, String> props, Set<String> hidden, List<String> added) {
        mProps = props;
        mHiddenFeatures = hidden;
        mAddedFeatures = added;
    }

    /** Builds the plan for a marked app. {@code profile} may be null: only the safe parts apply. */
    @NonNull
    public static MobileModePlan create(@Nullable DeviceProfile profile) {
        return create(profile, false);
    }

    /**
     * Builds the plan for a marked app. With {@code armAbi} the app also reads the ABI lists of an
     * ARM phone. That part is for the Java side of one app process only: the property file of the
     * user (native side, shared by every marked app) is built without it, so the dynamic linker
     * and the native bridge of the app keep the real list.
     */
    @NonNull
    public static MobileModePlan create(@Nullable DeviceProfile profile, boolean armAbi) {
        final Map<String, String> props = new HashMap<>();
        for (String[] entry : SAFE_BOOT_STATE) {
            props.put(entry[0], entry[1]);
        }
        putSanitizedBuildLabels(props);
        if (profile != null) {
            putProfileProps(props, profile);
        }
        if (armAbi) {
            putArmAbi(props);
        }
        // Only a phone profile hides the PC features. "This PC" (no profile) and a desktop profile
        // (a Googlebook) leave them, so the Play Store offers the desktop apps again.
        final Set<String> hidden = new HashSet<>();
        if (profile != null && !profile.isDesktop()) {
            hidden.addAll(DEFAULT_HIDDEN_FEATURES);
        }
        final List<String> added = new ArrayList<>();
        if (profile != null) {
            hidden.addAll(profile.getFeaturesToHide());
            added.addAll(profile.getFeaturesToAdd());
        }
        added.removeAll(hidden);
        return new MobileModePlan(props, hidden, added);
    }

    @NonNull
    public Map<String, String> getProps() {
        return mProps;
    }

    @NonNull
    Set<String> getHiddenFeatures() {
        return mHiddenFeatures;
    }

    @NonNull
    List<String> getAddedFeatures() {
        return mAddedFeatures;
    }

    // The real fingerprint and descriptions of this build end in "userdebug/test-keys". Without
    // a profile the app still must not read that.
    private static void putSanitizedBuildLabels(Map<String, String> props) {
        for (String key : FINGERPRINT_LIKE) {
            final String real = SystemProperties.get(key);
            final String clean = sanitize(real);
            if (!clean.equals(real)) {
                props.put(key, clean);
            }
        }
    }

    static String sanitize(String label) {
        return label.replace(TEST_KEYS, RELEASE_KEYS)
                .replace(":userdebug/", ":user/")
                .replace(":eng/", ":user/")
                .replace("-userdebug ", "-user ")
                .replace("-eng ", "-user ");
    }

    // The partition lists are replaced only where this build sets them, so the app finds the same
    // property names as before, with ARM values.
    private static void putArmAbi(Map<String, String> props) {
        props.put("ro.product.cpu.abi", ARM_ABI);
        for (String[] list : ARM_ABI_LISTS) {
            props.put("ro.product.cpu." + list[0], list[1]);
            for (String partition : ABI_PARTITIONS) {
                final String key = "ro." + partition + ".product.cpu." + list[0];
                if (!SystemProperties.get(key).isEmpty()) {
                    props.put(key, list[1]);
                }
            }
        }
    }

    private static void putProfileProps(Map<String, String> props, DeviceProfile profile) {
        for (String[] entry : PROFILE_TO_PROP) {
            putIfSet(props, entry[1], profile.get(entry[0]));
        }
        for (String[] entry : PROFILE_TO_PRODUCT_FIELD) {
            putProductField(props, entry[1], profile.get(entry[0]));
        }
        putFingerprint(props, profile.get("Build.FINGERPRINT"));
    }

    private static void putProductField(Map<String, String> props, String field, String value) {
        if (value == null) {
            return;
        }
        props.put("ro.product." + field, value);
        for (String partition : PARTITIONS) {
            props.put("ro.product." + partition + "." + field, value);
        }
    }

    private static void putFingerprint(Map<String, String> props, String value) {
        if (value == null) {
            return;
        }
        final String clean = sanitize(value);
        props.put("ro.build.fingerprint", clean);
        for (String partition : PARTITIONS) {
            props.put("ro." + partition + ".build.fingerprint", clean);
        }
    }

    private static void putIfSet(Map<String, String> props, String key, String value) {
        if (value != null) {
            props.put(key, value);
        }
    }
}
