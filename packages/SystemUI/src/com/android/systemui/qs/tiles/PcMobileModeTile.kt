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
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.widget.Switch
import com.android.internal.logging.MetricsLogger
import com.android.internal.pc.MobileModeController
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
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingObserver
import javax.inject.Inject

/**
 * Quick settings tile: the mobile mode (Settings.Secure pc_device_profile_enabled). The subtitle
 * shows the chosen device. Click switches the mode and restarts the marked apps; long click opens
 * the Settings page.
 */
class PcMobileModeTile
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
    secureSettings: SecureSettings,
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

    private val controller = MobileModeController(mContext)

    // The generation moves after every change of the switch or of the device, so one observer
    // is enough to redraw.
    private val setting =
        object :
            SettingObserver(
                secureSettings,
                mHandler,
                Settings.Secure.PC_DEVICE_PROFILE_GENERATION,
                userTracker.userId,
            ) {
            override fun handleValueChanged(value: Int, observedChange: Boolean) {
                handleRefreshState(null)
            }
        }

    override fun isAvailable(): Boolean = true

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
        controller.setEnabled(!controller.isEnabled)
    }

    override fun getLongClickIntent(): Intent =
        Intent()
            .setComponent(ComponentName(SETTINGS_PACKAGE, SYSTEM_SETTINGS_ACTIVITY))
            .putExtra(EXTRA_FRAGMENT_ARG_KEY, SETTINGS_ENTRY_KEY)

    override fun getTileLabel(): CharSequence =
        mContext.getString(R.string.quick_settings_pc_mobile_mode_label)

    override fun handleUpdateState(state: QSTile.BooleanState, arg: Any?) {
        state.value = controller.isEnabled
        state.state = if (state.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        state.label = getTileLabel()
        state.secondaryLabel = if (state.value) readProfileName() else ""
        state.contentDescription = state.label
        state.icon = maybeLoadResourceIcon(R.drawable.ic_qs_pc_mobile_mode)
        state.expandedAccessibilityClassName = Switch::class.java.name
    }

    // Empty when no device is chosen: the apps only get the locked phone state.
    private fun readProfileName(): String =
        controller.listProfiles().firstOrNull { it.id == controller.profileId }?.name
            ?: mContext.getString(R.string.quick_settings_pc_mobile_mode_this_pc)

    companion object {
        const val TILE_SPEC = "pc_mobile_mode"
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val SYSTEM_SETTINGS_ACTIVITY =
            "com.android.settings.Settings\$SystemDashboardActivity"
        // Scrolls Settings to the entry of the Device for Play Store page.
        private const val SETTINGS_ENTRY_KEY = "pc_mobile_mode"
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
    }
}
