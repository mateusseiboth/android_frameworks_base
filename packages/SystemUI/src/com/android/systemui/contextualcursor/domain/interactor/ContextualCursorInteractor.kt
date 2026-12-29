/*
 * Copyright (C) 2026 The Android Open Source Project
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

import com.android.systemui.CoreStartable
import com.android.systemui.contextualcursor.shared.model.ContextualCursorEntryPoint
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.statusbar.policy.domain.interactor.UserSetupInteractor
import com.android.systemui.user.domain.interactor.UserLogoutInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@SysUISingleton
class ContextualCursorInteractor
@Inject
constructor(
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val deviceProvisioningInteractor: DeviceProvisioningInteractor,
    private val userLogoutInteractor: UserLogoutInteractor,
    private val userSetupInteractor: UserSetupInteractor,
    private val gestureDetectionInteractor: GestureDetectionInteractor,
    private val secureSettingsRepository: SecureSettingsRepository,
    contextualCursorLauncher: ContextualCursorLauncher,
    @param:Background private val backgroundScope: CoroutineScope,
) : CoreStartable {
    private val shakeGestureListener = ShakeGestureListener(contextualCursorLauncher)

    // PC: no flag check. The shake is listened to only while the person is in (as in AOSP) and has
    // switched on the pointer actions and their shake (Settings, Mouse and touchpad, Smart pointer).
    override fun start() {
        backgroundScope.launch {
            /** The combination indicates user has been in a proper logged-in status */
            val isUserIn =
                combine(
                    userSetupInteractor.isUserSetUp,
                    userLogoutInteractor.isLogoutEnabled,
                    deviceProvisioningInteractor.isDeviceProvisioned,
                    deviceEntryInteractor.isDeviceEntered,
                ) { isUserSetup, isLoggedIn, isDeviceProvisioned, isDeviceEntered ->
                    isUserSetup && isLoggedIn && isDeviceProvisioned && isDeviceEntered
                }
            combine(
                    isUserIn,
                    secureSettingsRepository.boolSetting(SETTING_ENABLED, false),
                    secureSettingsRepository.boolSetting(SETTING_SHAKE, true),
                ) { isIn, isEnabled, isShakeEnabled ->
                    isIn && isEnabled && isShakeEnabled
                }
                .distinctUntilChanged()
                .collect { shouldListen ->
                    if (shouldListen) {
                        gestureDetectionInteractor.addShakeGestureListener(shakeGestureListener)
                    } else {
                        gestureDetectionInteractor.removeShakeGestureListener(shakeGestureListener)
                    }
                }
        }
        backgroundScope.launch {
            secureSettingsRepository
                .intSetting(SETTING_SHAKE_SENSITIVITY, DEFAULT_SENSITIVITY)
                .collect { gestureDetectionInteractor.setSensitivity(it) }
        }
    }

    private class ShakeGestureListener(private val launcher: ContextualCursorLauncher) :
        GestureDetectionInteractor.OnShakeGestureListener {
        override fun onShakeGestureDetected() {
            launcher.launch(ContextualCursorEntryPoint.CURSOR_SHAKE)
        }
    }

    private companion object {
        /** packages/apps/PcSmartPointer PointerSettings: the names must match. */
        const val SETTING_ENABLED = "pc_smart_pointer_enabled"
        const val SETTING_SHAKE = "pc_smart_pointer_shake"
        const val SETTING_SHAKE_SENSITIVITY = "pc_smart_pointer_shake_sensitivity"
        const val DEFAULT_SENSITIVITY = 1
    }
}
