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
import android.os.Build;
import android.os.Process;
import android.util.Slog;

import java.util.Map;

/**
 * Writes the plan into the static fields of {@link android.os.Build} of the current process.
 * Only the marked app processes call this; the system and every other app keep the real values.
 * Each field is read from the same system property the real {@code Build} reads, so the
 * fields and {@code SystemProperties} never disagree.
 *
 * @hide
 */
final class BuildSpoofer {
    private static final String TAG = "PcMobileMode";

    private BuildSpoofer() {}

    /** Build field to the property that feeds it. */
    private static final String[][] FIELDS = {
        {"ID", "ro.build.id"},
        {"DISPLAY", "ro.build.display.id"},
        {"PRODUCT", "ro.product.name"},
        {"DEVICE", "ro.product.device"},
        {"MANUFACTURER", "ro.product.manufacturer"},
        {"BRAND", "ro.product.brand"},
        {"MODEL", "ro.product.model"},
        {"HARDWARE", "ro.hardware"},
        {"BOOTLOADER", "ro.bootloader"},
        {"FINGERPRINT", "ro.build.fingerprint"},
        {"TYPE", "ro.build.type"},
        {"TAGS", "ro.build.tags"},
        // Only in the plan with the ARM processor (PhoneHardware).
        {"BOARD", "ro.product.board"},
        {"SOC_MANUFACTURER", "ro.soc.manufacturer"},
        {"SOC_MODEL", "ro.soc.model"},
    };

    /** Build ABI list to the property that feeds it, as in {@code Build}. */
    private static final String[][] ABI_FIELDS = {
        {"SUPPORTED_ABIS", "ro.product.cpu.abilist"},
        {"SUPPORTED_32_BIT_ABIS", "ro.product.cpu.abilist32"},
        {"SUPPORTED_64_BIT_ABIS", "ro.product.cpu.abilist64"},
    };

    static void apply(@NonNull Map<String, String> props) {
        for (String[] field : FIELDS) {
            final String value = props.get(field[1]);
            if (value != null) {
                set(Build.class, field[0], value);
            }
        }
        set(Build.VERSION.class, "SECURITY_PATCH", props.get("ro.build.version.security_patch"));
        final String type = props.get("ro.build.type");
        setBoolean("IS_USER", "user".equals(type));
        setBoolean("IS_USERDEBUG", "userdebug".equals(type));
        setBoolean("IS_ENG", "eng".equals(type));
        applyAbis(props);
    }

    /**
     * The ABI lists, only when the plan carries them (the ARM option). CPU_ABI and CPU_ABI2 come
     * from the list of this process' bitness, as {@code Build} computes them. The platform does
     * not load native code by these fields (the package manager chose the app's ABI at install,
     * and the zygote set up the native bridge from it before this runs), but app libraries such
     * as SoLoader and ReLinker do: that is why an app installed with x86 native code never gets
     * this plan ({@link MobileMode#isX86NativeApp}, #606).
     */
    private static void applyAbis(Map<String, String> props) {
        for (String[] field : ABI_FIELDS) {
            final String value = props.get(field[1]);
            if (value != null && !setStaticStringArray(Build.class, field[0], value.split(","))) {
                Slog.w(TAG, "Cannot set Build." + field[0]);
            }
        }
        final String list = props.get(Process.is64Bit()
                ? "ro.product.cpu.abilist64" : "ro.product.cpu.abilist32");
        if (list == null) {
            return;
        }
        final String[] abis = list.split(",");
        set(Build.class, "CPU_ABI", abis[0]);
        set(Build.class, "CPU_ABI2", abis.length > 1 ? abis[1] : "");
    }

    /**
     * Reflection cannot write these fields: ART marks the static finals of {@code Build} and
     * {@code Build.VERSION} write-protected and {@code Field.set} refuses them. JNI is allowed
     * to, so the write goes through the native side.
     */
    private static void set(Class<?> owner, String name, String value) {
        if (value == null) {
            return;
        }
        if (!setStaticString(owner, name, value)) {
            Slog.w(TAG, "Cannot set Build." + name);
        }
    }

    private static void setBoolean(String name, boolean value) {
        if (!setStaticBoolean(Build.class, name, value)) {
            Slog.w(TAG, "Cannot set Build." + name);
        }
    }

    private static native boolean setStaticString(Class<?> owner, String name, String value);

    private static native boolean setStaticStringArray(Class<?> owner, String name,
            String[] value);

    private static native boolean setStaticBoolean(Class<?> owner, String name, boolean value);
}
