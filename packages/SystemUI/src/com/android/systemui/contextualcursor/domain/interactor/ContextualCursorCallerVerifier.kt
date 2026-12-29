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

package com.android.systemui.contextualcursor.domain.interactor

import android.content.pm.PackageManager
import com.android.internal.util.HexDump
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

/**
 * PC: only Google's Magic Pointer may report a status. The bind permission (signature|privileged)
 * already limits callers to privileged apps; this narrows it to the one app the chip is for: the
 * caller's uid must hold its package, signed with Google's certificate. The same check as
 * packages/apps/PcDisplayCapture CallerVerifier.
 */
@SysUISingleton
class ContextualCursorCallerVerifier
@Inject
constructor(private val packageManager: PackageManager) {
    private val certificate: ByteArray = HexDump.hexStringToByteArray(GOOGLE_POINTER_CERTIFICATE)

    fun isMagicPointer(uid: Int): Boolean =
        packageManager.getPackagesForUid(uid)?.contains(GOOGLE_POINTER_PACKAGE) == true &&
            packageManager.hasSigningCertificate(uid, certificate, PackageManager.CERT_INPUT_SHA256)

    /** Whether [userId] has Google's Magic Pointer as a system app, signed by Google. */
    fun isMagicPointerInstalled(userId: Int): Boolean =
        try {
            isMagicPointer(
                packageManager.getPackageUidAsUser(
                    GOOGLE_POINTER_PACKAGE,
                    PackageManager.MATCH_SYSTEM_ONLY,
                    userId,
                )
            )
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    companion object {
        const val GOOGLE_POINTER_PACKAGE = "com.google.android.desktop.gpointer.app"

        /** SHA-256 of the certificate ContextualCursorPrebuilt.apk (Googlebook) is signed with. */
        private const val GOOGLE_POINTER_CERTIFICATE =
            "1333EA8C324F6005ECCAE8CA291FE3386185E01519E9D20C20120ADADB5CEC7B"
    }
}
