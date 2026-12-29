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

package com.android.server.pm;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Process;

import com.android.server.pm.pkg.AndroidPackage;

import libcore.util.HexEncoding;

/**
 * Sends Google Antigravity's terminal intents to PcTerminal (docs/pc-antigravity.md).
 *
 * <p>Antigravity opens its Linux terminal through the AOSP terminal contract: a VIEW of
 * {@code android-terminal://start} (the SSH key travels in the ClipData) and the SHARE_DIRECTORY
 * action, both with {@code setPackage("com.android.virtualization.terminal")}, after checking
 * that this package is enabled. On LineageOS for PCs that app (VmTerminalApp, in com.android.virt)
 * ships disabled and does not handle either intent; PcTerminal ({@code org.lineageos.pcterminal})
 * serves the contract from its AntigravityActivity and its provider. The owner's decision for
 * PcTerminal PR #5 was "não tem problema redirecionar no framework", so the package manager
 * answers these two intents with PcTerminal and reports the AOSP terminal as enabled, both only
 * for Antigravity signed by Google and only while PcTerminal resolves them. The real VmTerminalApp
 * is never enabled or touched.
 */
final class PcAntigravityRedirect {
    private static final String ANTIGRAVITY_PACKAGE = "com.google.android.apps.antigravity";
    /**
     * SHA-256 of the certificate Google signs Antigravity with (APK signature scheme v3), the same
     * digest PcTerminal's AntigravityActivity and AntigravityProvider check. A sideloaded app with
     * Antigravity's package name does not get the redirect.
     */
    private static final byte[] ANTIGRAVITY_CERT_SHA256 = HexEncoding.decode(
            "618fbe3ba053b7bc58d8b0e9899af7074af6f8a4005b4980d91d8ea842813215");

    private static final String AOSP_TERMINAL_PACKAGE = "com.android.virtualization.terminal";
    private static final String PC_TERMINAL_PACKAGE = "org.lineageos.pcterminal";
    private static final String ACTION_SHARE_DIRECTORY =
            "com.android.virtualization.terminal.action.SHARE_DIRECTORY";

    /** One redirected intent: the package Antigravity names, what it asks for, who answers. */
    private static final class Redirect {
        final String fromPackage;
        final String action;
        /** Data scheme the intent must carry, or null for any data (or none). */
        @Nullable final String scheme;
        final String toPackage;
        /** Data of the intent that checks PcTerminal still answers, or null for none. */
        @Nullable final Uri probeData;

        Redirect(String fromPackage, String action, @Nullable String scheme, String toPackage,
                @Nullable Uri probeData) {
            this.fromPackage = fromPackage;
            this.action = action;
            this.scheme = scheme;
            this.toPackage = toPackage;
            this.probeData = probeData;
        }

        boolean matches(@NonNull Intent intent) {
            return fromPackage.equals(intent.getPackage())
                    && action.equals(intent.getAction())
                    && (scheme == null || scheme.equals(intent.getScheme()));
        }

        @NonNull Intent buildProbe() {
            return new Intent(action).setPackage(toPackage).setData(probeData);
        }
    }

    private static final Redirect[] REDIRECTS = {
            new Redirect(AOSP_TERMINAL_PACKAGE, Intent.ACTION_VIEW, "android-terminal",
                    PC_TERMINAL_PACKAGE, Uri.parse("android-terminal://start")),
            new Redirect(AOSP_TERMINAL_PACKAGE, ACTION_SHARE_DIRECTORY, null,
                    PC_TERMINAL_PACKAGE, null),
    };

    private PcAntigravityRedirect() {
    }

    /**
     * The intent to resolve in place of {@code intent}: a copy aimed at PcTerminal when Antigravity
     * sends one of the redirected intents, otherwise null. The caller resolves the copy and keeps
     * the original when PcTerminal does not answer it.
     */
    @Nullable
    static Intent buildRedirectedIntent(@NonNull Computer computer, @NonNull Intent intent,
            int callingUid) {
        // Cheap checks first: this runs on every activity query.
        if (intent.getComponent() != null || intent.getPackage() == null) {
            return null;
        }
        final Redirect redirect = findRedirect(intent);
        if (redirect == null || !isAntigravity(computer, callingUid)) {
            return null;
        }
        return new Intent(intent).setPackage(redirect.toPackage);
    }

    /**
     * Reports the AOSP terminal as enabled to Antigravity while PcTerminal answers all the
     * redirected intents, so its "is the terminal enabled" check passes. {@code info} is the
     * caller's own copy.
     */
    static void applyTerminalEnabled(@NonNull Computer computer, @Nullable ApplicationInfo info,
            int callingUid, int userId) {
        if (info == null || info.enabled || !AOSP_TERMINAL_PACKAGE.equals(info.packageName)) {
            return;
        }
        if (!isAntigravity(computer, callingUid) || !isPcTerminalAnswering(computer, userId)) {
            return;
        }
        info.enabled = true;
    }

    @Nullable
    private static Redirect findRedirect(@NonNull Intent intent) {
        for (Redirect redirect : REDIRECTS) {
            if (redirect.matches(intent)) {
                return redirect;
            }
        }
        return null;
    }

    private static boolean isAntigravity(@NonNull Computer computer, int callingUid) {
        final AndroidPackage caller = computer.getPackage(callingUid);
        return caller != null
                && ANTIGRAVITY_PACKAGE.equals(caller.getPackageName())
                && caller.getSigningDetails().hasSha256Certificate(ANTIGRAVITY_CERT_SHA256);
    }

    private static boolean isPcTerminalAnswering(@NonNull Computer computer, int userId) {
        for (Redirect redirect : REDIRECTS) {
            // System uid: PcTerminal does not have to be visible to Antigravity for the check.
            if (computer.queryIntentActivitiesInternal(redirect.buildProbe(), null, 0,
                    Process.SYSTEM_UID, userId).isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
