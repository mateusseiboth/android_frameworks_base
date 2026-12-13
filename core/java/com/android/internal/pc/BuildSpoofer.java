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

    private static native boolean setStaticBoolean(Class<?> owner, String name, boolean value);
}
