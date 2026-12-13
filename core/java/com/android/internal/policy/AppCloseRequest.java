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

package com.android.internal.policy;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.UserHandle;

/**
 * A user close (header button, Alt+F4, taskbar, Overview) that an app answers itself.
 *
 * An activity that declares {@link #PROPERTY_HANDLES_CLOSE_REQUEST} is not removed on a user close.
 * Its package gets {@link #ACTION_CLOSE_REQUESTED} with the task id instead, the task stays up and the
 * app finishes it when it decides to (a Linux window asks its client first, which may ask to save).
 * Only system apps count, so an ordinary app is removed as before.
 */
public final class AppCloseRequest {
    /** Manifest property (boolean) of an activity that answers a user close itself. */
    public static final String PROPERTY_HANDLES_CLOSE_REQUEST =
            "org.lineageos.window.PROPERTY_HANDLES_CLOSE_REQUEST";
    /** Broadcast to the package of such an activity. */
    public static final String ACTION_CLOSE_REQUESTED = "org.lineageos.window.action.CLOSE_REQUESTED";
    /** The id (int) of the task asked to close. */
    public static final String EXTRA_TASK_ID = "org.lineageos.window.extra.TASK_ID";

    private AppCloseRequest() {}

    /** Whether the activity is a system app's and declares the property. */
    public static boolean isHandledByApp(@NonNull Context context, @Nullable ComponentName activity,
            int userId) {
        if (activity == null) {
            return false;
        }
        try {
            final PackageManager pm = context.createContextAsUser(UserHandle.of(userId), 0)
                    .getPackageManager();
            final ApplicationInfo app = pm.getApplicationInfo(activity.getPackageName(), 0);
            return (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && pm.getProperty(PROPERTY_HANDLES_CLOSE_REQUEST, activity).getBoolean();
        } catch (PackageManager.NameNotFoundException e) {
            // No such package or activity, or it does not declare the property.
            return false;
        }
    }

    /** Tells the app of the task to close it. Call it only when {@link #isHandledByApp}. */
    public static void send(@NonNull Context context, @NonNull ComponentName activity, int taskId,
            int userId) {
        final Intent request = new Intent(ACTION_CLOSE_REQUESTED)
                .setPackage(activity.getPackageName())
                .putExtra(EXTRA_TASK_ID, taskId)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        context.sendBroadcastAsUser(request, UserHandle.of(userId));
    }
}
