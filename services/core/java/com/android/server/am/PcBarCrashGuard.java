/*
 * Copyright (C) 2026 The LineageOS Project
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

import android.content.ContentResolver;
import android.content.Context;
import android.os.Handler;
import android.provider.Settings;
import android.util.Slog;

import java.util.List;
import java.util.Set;

/**
 * A PC's bar layout options that SystemUI and the launcher's taskbar build their windows from
 * (Settings > System > Taskbar): the auto hide of the taskbar and of the top bar, the dock and the
 * classic layout. When SystemUI or the launcher keeps crashing, they go back to their defaults, so
 * an option that crashes the bar cannot leave the person without a usable screen and without the
 * Settings page that turns it off (a Dell Latitude 7490 after turning on auto hide). SystemUI
 * restarts with the default layout on the change. The names are SystemUI's PcBarSettings: change
 * both together.
 */
final class PcBarCrashGuard {
    private static final String TAG = "PcBarCrashGuard";

    private static final Set<String> BAR_PROCESSES =
            Set.of("com.android.systemui", "com.android.launcher3");

    private static final List<String> LAYOUT_SETTINGS =
            List.of("pc_taskbar_autohide", "pc_top_bar_autohide", "pc_bar_dock", "pc_classic_bar");

    private PcBarCrashGuard() {}

    /**
     * Called when {@code processName} crashed again soon after its last crash. Runs on
     * {@code handler}: the caller holds the activity manager's locks, and writing a setting must
     * not.
     */
    static void onRepeatedCrash(Context context, Handler handler, String processName, int userId) {
        if (!BAR_PROCESSES.contains(processName)) return;
        handler.post(() -> resetLayout(context.getContentResolver(), processName, userId));
    }

    private static void resetLayout(ContentResolver resolver, String processName, int userId) {
        for (String name : LAYOUT_SETTINGS) {
            if (Settings.Secure.getIntForUser(resolver, name, 0, userId) == 0) continue;
            Slog.w(TAG, processName + " keeps crashing: " + name + " back to off, user " + userId);
            Settings.Secure.putIntForUser(resolver, name, 0, userId);
        }
    }
}
