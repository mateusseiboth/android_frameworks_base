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

package com.android.systemui.qs.pipeline.domain.autoaddable

import android.content.Context
import android.hardware.input.InputSettings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.pipeline.domain.model.AutoAddSignal
import com.android.systemui.qs.pipeline.domain.model.AutoAddTracking
import com.android.systemui.qs.pipeline.domain.model.AutoAddable
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tiles.PcTabletModeTile
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * [AutoAddable] for [PcTabletModeTile.TILE_SPEC]: adds the tile once on a PC with a touchscreen,
 * also on installs from before the tile existed. Removed by the user, it stays removed.
 */
@SysUISingleton
class PcTabletModeAutoAddable
@Inject
constructor(
    @Application private val context: Context,
    @Background private val bgDispatcher: CoroutineDispatcher,
) : AutoAddable {

    private val spec = TileSpec.create(PcTabletModeTile.TILE_SPEC)

    override fun autoAddSignal(userId: Int): Flow<AutoAddSignal> =
        flow {
                if (InputSettings.isPcTabletModeAvailable(context)) {
                    emit(AutoAddSignal.Add(spec))
                }
            }
            .flowOn(bgDispatcher)

    override val autoAddTracking: AutoAddTracking = AutoAddTracking.IfNotAdded(spec)

    override val description = "PcTabletModeAutoAddable ($autoAddTracking)"
}
