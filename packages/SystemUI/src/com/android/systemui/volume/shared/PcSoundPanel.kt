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

package com.android.systemui.volume.shared

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * The PC's Sound panel (the PcSound app): the system output, each app's output and app volume.
 * SystemUI only opens it; the per-app outputs are an audio policy that lives in PcSound's
 * persistent process. Where PcSound is not installed the callers keep their stock behavior.
 */
object PcSoundPanel {
    private const val ACTION = "org.lineageos.pcsound.action.SOUND_PANEL"
    private const val PACKAGE = "org.lineageos.pcsound"

    /** The panel, to start as the current user (ActivityStarter does). */
    fun buildIntent(): Intent =
        Intent(ACTION).setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** True when PcSound is installed and has the panel. */
    fun isAvailable(context: Context): Boolean =
        context.packageManager.resolveActivity(
            buildIntent(),
            PackageManager.ResolveInfoFlags.of(0),
        ) != null
}
