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

package com.android.systemui.desktop.phonehub

import com.android.systemui.CoreStartable
import com.android.systemui.desktop.phonehub.ui.PhoneHubViewModel
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface PhoneHubModule {

    /** Follows CapivaConnect's phone of the user on screen, while its main switch is on. */
    @Binds
    @IntoMap
    @ClassKey(PhoneHubRepository::class)
    fun bindPhoneHubRepository(repository: PhoneHubRepository): CoreStartable

    /** Opens the phone panel when the taskbar's CapivaConnect button is clicked. */
    @Binds
    @IntoMap
    @ClassKey(PhoneHubViewModel::class)
    fun bindPhoneHubViewModel(viewModel: PhoneHubViewModel): CoreStartable
}
