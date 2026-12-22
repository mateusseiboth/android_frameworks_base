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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * One device profile of the mobile mode, read from a {@code .properties} file in
 * {@link DeviceProfileProvider#PROFILES_DIR}. Keys follow the Aurora Store convention
 * ({@code Build.MODEL}, {@code Build.FINGERPRINT}, ...). Two extra keys are ours:
 * {@code Features.Add} and {@code Features.Hide}, comma separated feature names.
 *
 * @hide
 */
public final class DeviceProfile {
    static final String KEY_NAME = "UserReadableName";
    static final String KEY_DESKTOP = "Desktop";
    static final String KEY_FEATURES_ADD = "Features.Add";
    static final String KEY_FEATURES_HIDE = "Features.Hide";

    private final String mId;
    private final Properties mValues;

    DeviceProfile(@NonNull String id, @NonNull Properties values) {
        mId = id;
        mValues = values;
    }

    /** The file name without extension; the value stored in {@code pc_device_profile_id}. */
    @NonNull
    public String getId() {
        return mId;
    }

    /** The name shown to the user. Falls back to the id. */
    @NonNull
    public String getName() {
        return mValues.getProperty(KEY_NAME, mId);
    }

    /** The value of a profile key, or null when the profile does not set it. */
    @Nullable
    public String get(@NonNull String key) {
        final String value = mValues.getProperty(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * A copy of this profile with these values in place of its own (the user's edits, already
     * checked by {@link DeviceProfileEdit}). This profile is not changed.
     */
    @NonNull
    DeviceProfile withValues(@NonNull Map<String, String> values) {
        final Properties copy = new Properties();
        copy.putAll(mValues);
        copy.putAll(values);
        return new DeviceProfile(mId, copy);
    }

    /**
     * True for a desktop profile (a Googlebook): it keeps the PC features instead of hiding them
     * like a phone profile does.
     */
    public boolean isDesktop() {
        return "true".equals(get(KEY_DESKTOP));
    }

    @NonNull
    public List<String> getFeaturesToAdd() {
        return readList(KEY_FEATURES_ADD);
    }

    @NonNull
    public List<String> getFeaturesToHide() {
        return readList(KEY_FEATURES_HIDE);
    }

    private List<String> readList(String key) {
        final String raw = get(key);
        if (raw == null) {
            return Collections.emptyList();
        }
        final List<String> out = new ArrayList<>();
        for (String item : raw.split(",")) {
            final String name = item.trim();
            if (!name.isEmpty()) {
                out.add(name);
            }
        }
        return out;
    }
}
