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

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.desktop.PcBarSettings
import com.android.systemui.settings.UserTracker
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone of the person on screen, from CapivaConnect's PhoneHubService. Bound only while
 * CapivaConnect's main switch is on for that user: off, nothing of the app runs. Everything here
 * runs on the background handler, and messages are one-way, so the app never holds SystemUI.
 */
@SysUISingleton
class PhoneHubRepository
@Inject
constructor(
    @Application private val context: Context,
    @Background private val handler: Handler,
    private val userTracker: UserTracker,
    private val broadcastDispatcher: BroadcastDispatcher,
) : CoreStartable {

    private val _state = MutableStateFlow<PhoneHubState?>(null)

    /** Null while CapivaConnect is off, not installed, or before its first answer. */
    val state: StateFlow<PhoneHubState?> = _state.asStateFlow()

    private val _isEnabled = MutableStateFlow(false)

    /** CapivaConnect's main switch is on for the user on screen: the taskbar shows its button. */
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val executor = Executor { handler.post(it) }
    private val rebind = Runnable { bind() }
    private var connection: Connection? = null
    private var retriesLeft = MAX_RETRIES
    private var publishedBadge: Pair<Int, Int>? = null

    // UserTracker keeps its callbacks weakly: this one lives in a field.
    private val userCallback =
        object : UserTracker.Callback {
            override fun onUserChanging(newUser: Int, userContext: Context) = unbind()

            override fun onUserChanged(newUser: Int, userContext: Context) = bindAnew()
        }

    // The service only runs once its user is unlocked.
    private val unlockReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (connection?.service == null) bindAnew()
            }
        }

    // The main switch, in any user: only the user on screen counts.
    private val switchObserver =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                if (isSwitchOn(userTracker.userId) != (connection != null)) bindAnew()
            }
        }

    override fun start() {
        userTracker.addCallback(userCallback, executor)
        broadcastDispatcher.registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_UNLOCKED), executor, UserHandle.ALL)
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(PhoneHubContract.SETTING_ENABLED),
            false,
            switchObserver,
            UserHandle.USER_ALL,
        )
        handler.post(::bindAnew)
    }

    /** A click of the panel; [args] are the command's arguments of [PhoneHubContract]. */
    fun send(command: String, args: Bundle = Bundle()) {
        args.putString(PhoneHubContract.KEY_COMMAND, command)
        handler.post { connection?.sendCommand(args) }
    }

    /** A click came before the service answered: bind again if the retries gave up. */
    fun reconnect() {
        handler.post { if (connection == null) bindAnew() }
    }

    /** The user the panel's activities open in. */
    val userId: Int
        get() = userTracker.userId

    private fun bindAnew() {
        retriesLeft = MAX_RETRIES
        bind()
    }

    private fun bind() {
        unbind()
        val userId = userTracker.userId
        _isEnabled.value = isAvailable(userId)
        if (!_isEnabled.value) return
        // What the taskbar's button showed last time is old news.
        publishBadge(userId, null)
        val newConnection = Connection(userId)
        connection = newConnection
        if (newConnection.bind()) return
        unbind()
        retryLater()
    }

    // The login screen runs nobody's apps.
    private fun isAvailable(userId: Int): Boolean =
        !(UserManager.isHeadlessSystemUserMode() && userId == UserHandle.USER_SYSTEM) && isSwitchOn(userId)

    private fun isSwitchOn(userId: Int): Boolean =
        Settings.Secure.getIntForUser(context.contentResolver, PhoneHubContract.SETTING_ENABLED, 0, userId) == 1

    private fun unbind() {
        handler.removeCallbacks(rebind)
        connection?.let {
            it.unbind()
            publishBadge(it.userId, null)
        }
        connection = null
        _state.value = null
    }

    /**
     * The phone as the taskbar's CapivaConnect button shows it, for the launcher of [userId]
     * (PcBarSettings.PHONE_HUB_BADGE). Written only when it changes: the state comes often.
     */
    private fun publishBadge(userId: Int, state: PhoneHubState?) {
        val badge = userId to badgeOf(state)
        if (badge == publishedBadge) return
        publishedBadge = badge
        Settings.Secure.putIntForUser(context.contentResolver, PcBarSettings.PHONE_HUB_BADGE, badge.second, userId)
    }

    private fun badgeOf(state: PhoneHubState?): Int =
        when {
            state == null || !state.hasPhone -> PcBarSettings.PHONE_BADGE_NONE
            !state.isConnected -> PcBarSettings.PHONE_BADGE_AWAY
            state.battery in 0..100 -> state.battery
            else -> PcBarSettings.PHONE_BADGE_CONNECTED
        }

    private fun retryLater() {
        if (retriesLeft == 0) return
        retriesLeft--
        handler.postDelayed(rebind, RETRY_DELAY_MS)
    }

    /** What each message of the service changes; a bad one is dropped. */
    private val updates: Map<Int, (Bundle, PhoneHubState) -> PhoneHubState> =
        mapOf(
            PhoneHubContract.MSG_STATE to { data, current -> PhoneHubParser.parseState(data, current) },
            PhoneHubContract.MSG_ART to { data, current -> current.copy(art = PhoneHubParser.parseArt(data)) },
            PhoneHubContract.MSG_PHOTOS to { data, current -> current.copy(photos = PhoneHubParser.parsePhotos(data)) },
        )

    // The panel's content shows once the state came: until then nobody knows if a phone is paired.
    private fun onMessage(userId: Int, what: Int, data: Bundle) {
        val update = updates[what] ?: return
        val isFirst = _state.value == null
        if (isFirst && what != PhoneHubContract.MSG_STATE) return
        try {
            _state.value = update(data, _state.value ?: PhoneHubState())
        } catch (e: RuntimeException) {
            Log.w(TAG, "phone panel message $what not read: ${e.javaClass.simpleName}")
        }
        publishBadge(userId, _state.value)
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        val current = connection
        pw.println("enabled=${_isEnabled.value} user=${current?.userId} connected=${current?.service != null}")
        pw.println("badge=$publishedBadge")
        pw.println("state=${_state.value?.let { "phone=${it.hasPhone} connected=${it.isConnected}" }}")
    }

    /** The service of one user. What arrives after it was replaced is dropped. */
    private inner class Connection(val userId: Int) : ServiceConnection {
        var service: Messenger? = null
            private set

        private val replies =
            Messenger(
                object : Handler(handler.looper) {
                    override fun handleMessage(msg: Message) {
                        if (isCurrent) onMessage(userId, msg.what, msg.data)
                    }
                }
            )

        private val isCurrent
            get() = connection === this

        fun bind(): Boolean =
            try {
                context.bindServiceAsUser(
                    Intent().setComponent(PhoneHubContract.SERVICE),
                    this,
                    Context.BIND_AUTO_CREATE,
                    handler,
                    UserHandle.of(userId),
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "phone panel service of user $userId refused the binding")
                false
            }

        fun unbind() {
            send(Message.obtain(null, PhoneHubContract.MSG_UNREGISTER))
            service = null
            try {
                context.unbindService(this)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "phone panel service of user $userId was never bound")
            }
        }

        fun sendCommand(args: Bundle) {
            send(Message.obtain(null, PhoneHubContract.MSG_COMMAND).apply { data = args })
        }

        private fun send(message: Message) {
            message.replyTo = replies
            try {
                service?.send(message)
            } catch (e: RemoteException) {
                Log.w(TAG, "phone panel service of user $userId is gone")
            }
        }

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (!isCurrent) return
            retriesLeft = MAX_RETRIES
            service = Messenger(binder)
            send(Message.obtain(null, PhoneHubContract.MSG_REGISTER))
        }

        // The system binds it again when the service comes back.
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            if (!isCurrent) return
            _state.value = null
            publishBadge(userId, null)
        }

        // An update of the app, or too many crashes: only a new binding works.
        override fun onBindingDied(name: ComponentName) {
            if (!isCurrent) return
            this@PhoneHubRepository.unbind()
            retryLater()
        }
    }

    private companion object {
        const val TAG = "PhoneHub"
        const val MAX_RETRIES = 6
        const val RETRY_DELAY_MS = 10_000L
    }
}
