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

import android.os.UserHandle
import com.android.systemui.CoreStartable
import com.android.systemui.common.domain.interactor.PackageChangeInteractor
import com.android.systemui.contextualcursor.shared.model.ContextualCursorEntryPoint
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.statusbar.policy.domain.interactor.UserSetupInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.user.domain.interactor.UserLogoutInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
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
    private val selectedUserInteractor: SelectedUserInteractor,
    private val packageChangeInteractor: PackageChangeInteractor,
    private val callerVerifier: ContextualCursorCallerVerifier,
    contextualCursorLauncher: ContextualCursorLauncher,
    @param:Background private val backgroundScope: CoroutineScope,
) : CoreStartable {
    private val shakeGestureListener = ShakeGestureListener(contextualCursorLauncher)

    // PC: no flag check. The shake is listened to only while the person is in (as in AOSP) and one
    // pointer wants it: Smart pointer with its shake on (Settings, Mouse and touchpad, Smart
    // pointer), or Google's Magic Pointer installed and not switched off in its own settings, with the
    // same shake switch on (Settings, Mouse and touchpad, Shake to open Magic Pointer). The shake is
    // off until the person turns it on (#606: ordinary moves opened Magic Pointer again and again).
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
            val isSmartPointerShakeOn =
                combine(
                    secureSettingsRepository.boolSetting(SETTING_ENABLED, false),
                    secureSettingsRepository.boolSetting(SETTING_SHAKE, false),
                ) { isEnabled, isShakeEnabled ->
                    isEnabled && isShakeEnabled
                }
            val isMagicPointerShakeOn =
                combine(
                    secureSettingsRepository.boolSetting(SETTING_MAGIC_POINTER_ENABLED, true),
                    secureSettingsRepository.boolSetting(SETTING_SHAKE, false),
                    isMagicPointerInstalled(),
                ) { isEnabled, isShakeEnabled, isInstalled ->
                    isEnabled && isShakeEnabled && isInstalled
                }
            combine(isUserIn, isSmartPointerShakeOn, isMagicPointerShakeOn) {
                    isIn,
                    isSmartPointerOn,
                    isMagicPointerOn ->
                    isIn && (isSmartPointerOn || isMagicPointerOn)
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

    /** Google's Magic Pointer, Google-signed, in the current user; checked again on its updates. */
    private fun isMagicPointerInstalled(): Flow<Boolean> =
        selectedUserInteractor.selectedUser.flatMapLatest { userId ->
            packageChangeInteractor
                .packageChanged(
                    UserHandle.of(userId),
                    ContextualCursorCallerVerifier.GOOGLE_POINTER_PACKAGE,
                )
                .map {}
                .onStart { emit(Unit) }
                .map { callerVerifier.isMagicPointerInstalled(userId) }
        }

    private class ShakeGestureListener(private val launcher: ContextualCursorLauncher) :
        GestureDetectionInteractor.OnShakeGestureListener {
        override fun onShakeGestureDetected() {
            launcher.launch(ContextualCursorEntryPoint.CURSOR_SHAKE)
        }
    }

    private companion object {
        /**
         * packages/apps/PcSmartPointer PointerSettings and Settings PcMagicPointerPreferenceControllers:
         * the names must match. The shake switch and sensitivity are shared by both pointers.
         */
        const val SETTING_ENABLED = "pc_smart_pointer_enabled"
        const val SETTING_SHAKE = "pc_smart_pointer_shake"
        const val SETTING_SHAKE_SENSITIVITY = "pc_smart_pointer_shake_sensitivity"

        /** Google's Magic Pointer: its own on/off switch, on unless it was turned off there. */
        const val SETTING_MAGIC_POINTER_ENABLED = "use_contextual_cursor"
        const val DEFAULT_SENSITIVITY = 1
    }
}
