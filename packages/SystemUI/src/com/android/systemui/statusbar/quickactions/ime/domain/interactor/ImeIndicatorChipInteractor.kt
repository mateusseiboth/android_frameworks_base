/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.ime.domain.interactor

import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.android.systemui.Flags
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.inputmethod.data.repository.InputMethodRepository
import com.android.systemui.inputmethod.domain.interactor.InputMethodInteractor
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.statusbar.policy.domain.interactor.UserSetupInteractor
import com.android.systemui.statusbar.quickactions.ime.shared.model.ImeIndicatorChipModel
import com.android.systemui.statusbar.quickactions.ime.shared.model.languageCodeOf
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.user.domain.interactor.HeadlessSystemUserMode
import com.android.systemui.user.domain.interactor.UserLogoutInteractor
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Interactor for managing the state of the IME indicator chip in the status bar. */
@SysUISingleton
class ImeIndicatorChipInteractor
@Inject
constructor(
    @param:Background private val scope: CoroutineScope,
    private val inputMethodInteractor: InputMethodInteractor,
    private val inputMethodRepository: InputMethodRepository,
    private val userRepository: UserRepository,
    private val secureSettings: SecureSettings,
    private val userSetupInteractor: UserSetupInteractor,
    private val userLogoutInteractor: UserLogoutInteractor,
    private val deviceProvisioningInteractor: DeviceProvisioningInteractor,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val headlessSystemUserMode: HeadlessSystemUserMode,
    private val broadcastDispatcher: BroadcastDispatcher,
) {
    private val isFeatureEnabled: Boolean
        get() = Flags.statusBarImeChip()

    // Whether a person is logged in, as opposed to the login screen being up. Logout being enabled
    // says so where it comes from the device policy or from UserManager's logoutability. On a
    // headless system user device the login screen is the headless system user (user 0), so any
    // other current user is a person who signed in, whether or not logout is enabled for it (no
    // logout policy, or a logoutability check that fails for another reason).
    private val isPersonSignedIn: Flow<Boolean> =
        combine(
            userLogoutInteractor.isLogoutEnabled,
            userRepository.isCurrentUserHeadlessSystemUser,
        ) { isLogoutEnabled, isOnLoginScreen ->
            isLogoutEnabled ||
                (headlessSystemUserMode.isHeadlessSystemUserMode() && !isOnLoginScreen)
        }

    // The IME chip can be shown when:
    // 1. the user is logged in and the device is unlocked, to allow the user to switch between
    // their enabled IME subtypes, or
    // 2. the device is not provisioned or the user is not set up, to allow a new user to switch
    // between default IME subtypes while completing the setup process.
    // The chip is not shown on the lock screen or login screen since it isn't needed in these
    // cases.
    //
    // TODO(b/485341693): Long term, it would be better to have a mechanism to switch between IME
    // subtypes in OOBE that doesn't rely on the status bar. When this has been implemented, we can
    // go back to showing the IME chip only when the user is logged in and device is unlocked.
    private val isUnlockedOrInSetup: Flow<Boolean> =
        combine(
            userSetupInteractor.isUserSetUp,
            isPersonSignedIn,
            deviceProvisioningInteractor.isDeviceProvisioned,
            deviceEntryInteractor.isDeviceEntered,
        ) { isUserSetUp, isLoggedIn, isDeviceProvisioned, isDeviceEntered ->
            (isLoggedIn && isDeviceEntered) || !isDeviceProvisioned || !isUserSetUp
        }

    /** The current state of the IME indicator chip. */
    val chipModel: StateFlow<ImeIndicatorChipModel> =
        isUnlockedOrInSetup
            .map { it && isFeatureEnabled }
            .flatMapLatest { preconditionsMet ->
                if (preconditionsMet) {
                    userRepository.selectedUserInfo.flatMapLatest { userInfo ->
                        val user = userInfo.userHandle
                        // Right after a switch from the login screen (user 0 on a headless system
                        // user device) the input method service may not have loaded the person's
                        // subtypes yet, so the first answer can be false while
                        // ENABLED_INPUT_METHODS never changes afterwards (#369). The service loads
                        // them while the user unlocks, before ACTION_USER_UNLOCKED, and tells a
                        // change of input method with ACTION_INPUT_METHOD_CHANGED: both ask again.
                        val inputMethodEvents =
                            broadcastDispatcher.broadcastFlow(
                                IntentFilter().apply {
                                    addAction(Intent.ACTION_USER_UNLOCKED)
                                    addAction(Intent.ACTION_INPUT_METHOD_CHANGED)
                                },
                                user = user,
                            )
                        val hasMultipleEnabledImesOrSubtypes =
                            merge(
                                    secureSettings.observerFlow(
                                        user.identifier,
                                        Settings.Secure.ENABLED_INPUT_METHODS,
                                    ),
                                    inputMethodEvents,
                                )
                                .onStart { emit(Unit) }
                                .mapLatest {
                                    inputMethodInteractor.hasMultipleEnabledImesOrSubtypes(
                                        user.identifier
                                    )
                                }

                        // The language code is told apart from the other enabled subtypes of the
                        // same language, so it is worked out with them. The selected subtype is
                        // looked up again on the same events: read at the login, before the
                        // subtypes loaded, it was none, and the chip kept the keyboard icon
                        // instead of EN or RU until the language changed by hand (#369).
                        val selectedSubtypeAndCode =
                            inputMethodEvents
                                .onStart { emit(Unit) }
                                .flatMapLatest {
                                    inputMethodRepository.selectedInputMethodSubtype(user)
                                }
                                .mapLatest { subtype ->
                                    val code =
                                        subtype?.let {
                                            languageCodeOf(
                                                it,
                                                inputMethodRepository.selectedInputMethodSubtypes(
                                                    user
                                                ),
                                            )
                                        }
                                    subtype to code
                                }

                        combine(hasMultipleEnabledImesOrSubtypes, selectedSubtypeAndCode) {
                            isVisible,
                            (subtype, code) ->
                            ImeIndicatorChipModel(
                                isVisible = isVisible,
                                selectedSubtype = subtype,
                                languageCode = code,
                            )
                        }
                    }
                } else {
                    flowOf(ImeIndicatorChipModel(isVisible = false, selectedSubtype = null))
                }
            }
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = ImeIndicatorChipModel(isFeatureEnabled, selectedSubtype = null),
            )

    fun toggleInputMethodPicker(displayId: Int) {
        scope.launch {
            inputMethodRepository.toggleInputMethodPicker(
                showAuxiliarySubtypes = true,
                entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP,
                displayId = displayId,
            )
        }
    }

    fun hideInputMethodPicker(displayId: Int) {
        scope.launch { inputMethodRepository.hideInputMethodPicker(displayId) }
    }
}
