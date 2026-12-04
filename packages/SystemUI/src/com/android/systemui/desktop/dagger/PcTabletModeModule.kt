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

import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.pipeline.domain.autoaddable.PcTabletModeAutoAddable
import com.android.systemui.qs.pipeline.domain.model.AutoAddable
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.PcTabletModeTile
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig
import com.android.systemui.res.R
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoMap
import dagger.multibindings.IntoSet
import dagger.multibindings.StringKey

/** The tablet mode tile of a PC with a touchscreen. */
@Module
interface PcTabletModeModule {

    @Binds
    @IntoMap
    @StringKey(PcTabletModeTile.TILE_SPEC)
    fun bindPcTabletModeTile(tile: PcTabletModeTile): QSTileImpl<*>

    @Binds @IntoSet fun bindPcTabletModeAutoAddable(impl: PcTabletModeAutoAddable): AutoAddable

    companion object {
        @Provides
        @IntoMap
        @StringKey(PcTabletModeTile.TILE_SPEC)
        fun providePcTabletModeTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(PcTabletModeTile.TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = com.android.settingslib.R.drawable.ic_media_tablet,
                        labelRes = R.string.quick_settings_pc_tablet_mode_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.UTILITIES,
            )
    }
}
