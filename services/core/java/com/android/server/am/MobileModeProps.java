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
package com.android.server.am;

import android.annotation.Nullable;
import android.os.FileUtils;
import android.util.ArrayMap;
import android.util.Slog;

import com.android.internal.pc.DeviceProfileEdit;
import com.android.internal.pc.DeviceProfileProvider;
import com.android.internal.pc.MobileModePlan;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;

/**
 * Writes the system properties a marked app must see, as one {@code name=value} per line, for the
 * zygote to read when it forks the app (the native side of the mobile mode, see
 * {@code com_android_internal_os_PcPropOverlay.cpp}). The values are the ones of
 * {@link MobileModePlan}, so Java and native readers agree.
 */
final class MobileModeProps {
    private static final String TAG = "PcMobileMode";
    private static final File DIR = new File("/data/system/pc-mobile-mode");

    // The profile id and edits written last for each user, so the file is rewritten only when
    // one of them changes.
    private final ArrayMap<Integer, String> mWritten = new ArrayMap<>();

    /**
     * Makes sure the file of this user holds the properties of this profile with the user's
     * edits ({@code Settings.Secure.PC_DEVICE_PROFILE_EDITS}, may be null). Never throws.
     */
    synchronized void ensureWritten(int userId, @Nullable String profileId,
            @Nullable String edits) {
        final String id = profileId == null ? "" : profileId;
        final String written = id + '\n' + (edits == null ? "" : edits);
        if (written.equals(mWritten.get(userId))) {
            return;
        }
        try {
            write(userId, id, edits);
            mWritten.put(userId, written);
        } catch (IOException | RuntimeException e) {
            Slog.w(TAG, "Cannot write the property overrides of user " + userId, e);
        }
    }

    private void write(int userId, String profileId, @Nullable String edits) throws IOException {
        final Map<String, String> props = new TreeMap<>(MobileModePlan.create(
                DeviceProfileEdit.apply(new DeviceProfileProvider().find(profileId), edits))
                .getProps());
        final StringBuilder text = new StringBuilder();
        props.forEach((name, value) -> text.append(name).append('=').append(value).append('\n'));
        DIR.mkdirs();
        FileUtils.setPermissions(DIR, 0755, -1, -1);
        final File file = new File(DIR, userId + ".props");
        final File temp = new File(DIR, userId + ".props.tmp");
        Files.write(temp.toPath(), text.toString().getBytes(StandardCharsets.UTF_8));
        FileUtils.setPermissions(temp, 0644, -1, -1);
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
