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

package com.android.server.input;

import android.annotation.NonNull;
import android.os.FileUtils;
import android.util.Slog;
import android.view.InputDevice;

import java.io.File;
import java.io.IOException;

/**
 * USB input devices wired inside the PC. Android counts every USB device as external, but many
 * laptops put their touchscreen or keyboard, with any pointing interface the keyboard has, on an
 * internal USB port.
 */
final class PcBuiltInUsb {

    private static final String TAG = "PcBuiltInUsb";

    // BUS_USB of linux/input.h.
    private static final int BUS_USB = 0x03;

    private PcBuiltInUsb() {
    }

    /** Whether the device is on USB and every USB device up to the root hub is fixed. */
    static boolean isBuiltIn(@NonNull NativeInputManagerService nativeService,
            @NonNull InputDevice device) {
        return device.getDeviceBus() == BUS_USB
                && isFixedUsbDevice(nativeService.getSysfsRootPath(device.getId()));
    }

    /**
     * Whether every USB device between the input device and the root hub is fixed: the firmware
     * (ACPI _UPC/_PLD, or the xHCI port's Device Removable bit) marks the port hard-wired. A touch
     * monitor's controller can sit on a fixed port of the monitor's own hub, but that hub is
     * plugged into a removable port, so it does not count.
     */
    private static boolean isFixedUsbDevice(String sysfsRootPath) {
        if (sysfsRootPath == null) {
            return false;
        }
        boolean sawUsbDevice = false;
        for (File dir = new File(sysfsRootPath); dir != null; dir = dir.getParentFile()) {
            // The root hub (usb1, usb2...) ends the chain.
            if (dir.getName().matches("usb\\d+")) {
                return sawUsbDevice;
            }
            final File removable = new File(dir, "removable");
            if (!removable.isFile()) {
                continue;
            }
            if (!"fixed".equals(readAttribute(removable))) {
                return false;
            }
            sawUsbDevice = true;
        }
        return false;
    }

    private static String readAttribute(@NonNull File file) {
        try {
            return FileUtils.readTextFile(file, 32, null).trim();
        } catch (IOException e) {
            Slog.w(TAG, "Cannot read " + file, e);
            return null;
        }
    }
}
