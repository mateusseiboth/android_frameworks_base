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

package com.android.systemui.desktop.dagger

import com.android.systemui.CoreStartable
import com.android.systemui.desktop.PcMergedShadeStartable
import com.android.systemui.desktop.PcSingleBarRestartStartable
import com.android.systemui.desktop.PcSingleBarTaskbarStartable
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface PcSingleBarModule {

    /** Starts SystemUI again when the single bar layout is switched on or off. */
    @Binds
    @IntoMap
    @ClassKey(PcSingleBarRestartStartable::class)
    fun bindPcSingleBarRestartStartable(startable: PcSingleBarRestartStartable): CoreStartable

    /** Hides the single bar's status window while the taskbar is hidden. */
    @Binds
    @IntoMap
    @ClassKey(PcSingleBarTaskbarStartable::class)
    fun bindPcSingleBarTaskbarStartable(startable: PcSingleBarTaskbarStartable): CoreStartable

    /** Closes the quick settings with the notifications, and the other way, in the single bar. */
    @Binds
    @IntoMap
    @ClassKey(PcMergedShadeStartable::class)
    fun bindPcMergedShadeStartable(startable: PcMergedShadeStartable): CoreStartable
}
