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

package com.android.systemui.globalactions.shared.model

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemProperties

/**
 * "Restart to Windows" on a PC that also starts Windows. pc-installd puts
 * `androidboot.pc.windows=<entry>` on the LineageOS entries of the startup menu only when the menu
 * shows a Windows entry and GRUB can start it once, so an empty `ro.boot.pc.windows` means the item
 * stays out. PcInstaller's RestartToWindowsActivity asks, sets GRUB's next entry and restarts.
 */
object RestartToWindows {
    private const val PROP_WINDOWS_ENTRY = "ro.boot.pc.windows"
    private const val ACTION = "org.lineageos.pcinstaller.action.RESTART_TO_WINDOWS"
    private const val PACKAGE = "org.lineageos.pcinstaller"

    /** The activity that asks and restarts, started as the current user. */
    @JvmStatic
    fun buildIntent(): Intent =
        Intent(ACTION).setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** True when the startup menu can start Windows once and PcInstaller has the activity. */
    @JvmStatic
    fun isAvailable(context: Context): Boolean =
        SystemProperties.get(PROP_WINDOWS_ENTRY).isNotEmpty() &&
            context.packageManager.resolveActivity(
                buildIntent(),
                PackageManager.ResolveInfoFlags.of(0),
            ) != null
}
