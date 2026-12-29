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

package com.google.android.systemui.contextualcursor.ui.app

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.UserHandle
import android.util.Log
import com.android.systemui.contextualcursor.data.repository.ContextualCursorStatusRepository
import com.android.systemui.contextualcursor.domain.interactor.ContextualCursorCallerVerifier
import com.google.android.systemui.contextualcursor.aidl.IContextualCursorService
import javax.inject.Inject

/**
 * PC: the status service Google's Magic Pointer binds to, by this exact component name
 * (com.android.systemui/com.google.android.systemui.contextualcursor.ui.app.ContextualCursorService),
 * holding com.google.android.systemui.contextualcursor.BIND_STATUS_SERVICE. Declared singleUser,
 * like the Googlebook's, so the Magic Pointer of any user reaches the SystemUI that draws the status
 * bar. What it reports drives the Magic Pointer status bar chip.
 */
class ContextualCursorService
@Inject
constructor(
    private val repository: ContextualCursorStatusRepository,
    private val callerVerifier: ContextualCursorCallerVerifier,
) : Service() {
    private val binder =
        object : IContextualCursorService.Stub() {
            override fun updateAppStatus(status: Int) {
                val uid = Binder.getCallingUid()
                if (!callerVerifier.isMagicPointer(uid)) {
                    Log.w(TAG, "Ignoring a status from uid $uid")
                    return
                }
                repository.update(UserHandle.getUserId(uid), status)
            }
        }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onUnbind(intent: Intent): Boolean {
        repository.clear()
        return false
    }

    private companion object {
        const val TAG = "ContextualCursorService"
    }
}
