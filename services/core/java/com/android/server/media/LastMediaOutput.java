/*
 * Copyright (C) 2026 LineageOS for PCs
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

package com.android.server.media;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.os.SystemProperties;

/**
 * The wired or USB output the user last chose for media (a USB DAC, headphones, the speaker), kept
 * across reboots so {@link AudioManagerRouteController} can choose it again when it shows up (#317).
 *
 * <p>It is one system property, "type,address", so it is readable before the first user unlocks, which
 * is when a USB DAC already connected at power on is registered. The address is empty when the route
 * was chosen without one, and then any device of that type matches.
 */
final class LastMediaOutput {
    static final String PROPERTY = "persist.sys.pc.audio.last_output";

    private LastMediaOutput() {}

    static void remember(@NonNull AudioDeviceAttributes device) {
        SystemProperties.set(PROPERTY, device.getType() + "," + device.getAddress());
    }

    static void forget() {
        if (read() != null) {
            SystemProperties.set(PROPERTY, "");
        }
    }

    /** The remembered output as attributes for {@code setPreferredDeviceForStrategy}, or null. */
    @Nullable
    static AudioDeviceAttributes read() {
        return parse(SystemProperties.get(PROPERTY, ""));
    }

    @Nullable
    static AudioDeviceAttributes parse(@NonNull String value) {
        final int comma = value.indexOf(',');
        if (comma < 1) {
            return null;
        }
        try {
            return new AudioDeviceAttributes(
                    AudioDeviceAttributes.ROLE_OUTPUT,
                    Integer.parseInt(value.substring(0, comma)),
                    value.substring(comma + 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Whether the device that was just connected is the remembered output. */
    static boolean isRemembered(@NonNull AudioDeviceInfo device, @Nullable AudioDeviceAttributes saved) {
        return saved != null
                && device.isSink()
                && device.getType() == saved.getType()
                && (saved.getAddress().isEmpty() || saved.getAddress().equals(device.getAddress()));
    }
}
