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
import android.util.Slog;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Finds device profiles by id. A new profile is a new file in {@link #PROFILES_DIR}; no code.
 * Used by the app process (to apply the profile) and by the Settings UI (to list them).
 *
 * @hide
 */
public final class DeviceProfileProvider {
    private static final String TAG = "PcMobileMode";
    private static final String EXTENSION = ".properties";
    // The id becomes a file name: letters, digits, underscore and dash only (no path tricks).
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** Where the profiles live. */
    public static final String PROFILES_DIR = "/product/etc/pc-device-profiles";

    private final File mDir;

    public DeviceProfileProvider() {
        this(new File(PROFILES_DIR));
    }

    DeviceProfileProvider(@NonNull File dir) {
        mDir = dir;
    }

    /** Returns the profile with this id, or null when the id is empty, invalid or has no file. */
    @Nullable
    public DeviceProfile find(@Nullable String id) {
        if (id == null || !VALID_ID.matcher(id).matches()) {
            return null;
        }
        return read(new File(mDir, id + EXTENSION));
    }

    /** All profiles, sorted by the name shown to the user. For the Settings list. */
    @NonNull
    public List<DeviceProfile> list() {
        final List<DeviceProfile> out = new ArrayList<>();
        final File[] files = mDir.listFiles((dir, name) -> name.endsWith(EXTENSION));
        if (files == null) {
            return out;
        }
        Arrays.stream(files).map(this::read).filter(p -> p != null).forEach(out::add);
        out.sort(Comparator.comparing(DeviceProfile::getName));
        return out;
    }

    @Nullable
    private DeviceProfile read(File file) {
        final String name = file.getName();
        final String id = name.substring(0, name.length() - EXTENSION.length());
        if (!VALID_ID.matcher(id).matches() || !file.isFile()) {
            return null;
        }
        final Properties values = new Properties();
        try (InputStream in = new FileInputStream(file)) {
            values.load(in);
        } catch (IOException e) {
            Slog.w(TAG, "Cannot read device profile " + file, e);
            return null;
        }
        return new DeviceProfile(id, values);
    }
}
