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

package com.android.systemui.qs.tiles

import android.content.ComponentName
import android.content.Intent
import android.hardware.input.InputSettings
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.widget.Switch
import com.android.internal.logging.MetricsLogger
import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.GlobalSettings
import com.android.systemui.util.settings.SettingObserver
import javax.inject.Inject

/**
 * Quick settings tile: tablet mode of a PC with a touchscreen (Settings.Global pc_tablet_mode). The
 * system turns the built-in keyboard and touchpad off while it is on.
 */
class PcTabletModeTile
@Inject
constructor(
    host: QSHost,
    uiEventLogger: QsEventLogger,
    @Background backgroundLooper: Looper,
    @Main mainHandler: Handler,
    falsingManager: FalsingManager,
    metricsLogger: MetricsLogger,
    statusBarStateController: StatusBarStateController,
    activityStarter: ActivityStarter,
    qsLogger: QSLogger,
    globalSettings: GlobalSettings,
    userTracker: UserTracker,
) :
    QSTileImpl<QSTile.BooleanState>(
        host,
        uiEventLogger,
        backgroundLooper,
        mainHandler,
        falsingManager,
        metricsLogger,
        statusBarStateController,
        activityStarter,
        qsLogger,
    ) {

    // The system also switches it when a 2-in-1 folds or unfolds.
    private val setting =
        object :
            SettingObserver(
                globalSettings,
                mHandler,
                InputSettings.PC_TABLET_MODE,
                userTracker.userId,
            ) {
            override fun handleValueChanged(value: Int, observedChange: Boolean) {
                handleRefreshState(value)
            }
        }

    override fun isAvailable(): Boolean = InputSettings.isPcTabletModeAvailable(mContext)

    override fun newTileState(): QSTile.BooleanState = QSTile.BooleanState()

    override fun handleSetListening(listening: Boolean) {
        super.handleSetListening(listening)
        setting.setListening(listening)
    }

    override fun handleDestroy() {
        super.handleDestroy()
        setting.setListening(false)
    }

    override fun handleClick(expandable: Expandable?) {
        InputSettings.setPcTabletModeEnabled(mContext, !mState.value)
    }

    override fun getLongClickIntent(): Intent =
        Intent()
            .setComponent(ComponentName(SETTINGS_PACKAGE, SYSTEM_SETTINGS_ACTIVITY))
            .putExtra(EXTRA_FRAGMENT_ARG_KEY, InputSettings.PC_TABLET_MODE)

    override fun getTileLabel(): CharSequence =
        mContext.getString(R.string.quick_settings_pc_tablet_mode_label)

    override fun handleUpdateState(state: QSTile.BooleanState, arg: Any?) {
        val value = arg as? Int ?: setting.value
        state.value = value != 0
        state.state = if (state.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        state.label = getTileLabel()
        state.contentDescription = state.label
        state.icon = maybeLoadResourceIcon(com.android.settingslib.R.drawable.ic_media_tablet)
        state.expandedAccessibilityClassName = Switch::class.java.name
    }

    companion object {
        const val TILE_SPEC = "pc_tablet_mode"
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val SYSTEM_SETTINGS_ACTIVITY =
            "com.android.settings.Settings\$SystemDashboardActivity"
        // Scrolls Settings to the tablet mode switch.
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
    }
}
