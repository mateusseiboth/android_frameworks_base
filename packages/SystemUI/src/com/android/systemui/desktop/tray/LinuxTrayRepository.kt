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

package com.android.systemui.desktop.tray

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.settings.UserTracker
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The tray icons of the Linux apps, from PcWayland's TrayService of the user on screen. Everything
 * here runs on the background handler, and messages are one-way: an app or a service that hangs
 * never holds SystemUI.
 */
@SysUISingleton
class LinuxTrayRepository
@Inject
constructor(
    @Application private val context: Context,
    @Background private val handler: Handler,
    private val userTracker: UserTracker,
    private val broadcastDispatcher: BroadcastDispatcher,
) : CoreStartable {

    private val _items = MutableStateFlow<List<LinuxTrayItem>>(emptyList())
    val items: StateFlow<List<LinuxTrayItem>> = _items.asStateFlow()

    private val executor = Executor { handler.post(it) }
    private val rebind = Runnable { bind() }
    private var connection: Connection? = null
    private var retriesLeft = MAX_RETRIES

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

    override fun start() {
        userTracker.addCallback(userCallback, executor)
        broadcastDispatcher.registerReceiver(
            unlockReceiver,
            IntentFilter(Intent.ACTION_USER_UNLOCKED),
            executor,
            UserHandle.ALL,
        )
        handler.post(::bindAnew)
    }

    fun send(id: Int, action: LinuxTrayAction, argument: Int = 0) {
        handler.post { connection?.sendAction(id, action, argument) }
    }

    private fun bindAnew() {
        retriesLeft = MAX_RETRIES
        bind()
    }

    private fun bind() {
        unbind()
        val userId = userTracker.userId
        // The login screen: nobody's apps run there.
        if (UserManager.isHeadlessSystemUserMode() && userId == UserHandle.USER_SYSTEM) return
        val newConnection = Connection(userId)
        connection = newConnection
        if (newConnection.bind()) return
        unbind()
        retryLater()
    }

    private fun unbind() {
        handler.removeCallbacks(rebind)
        connection?.unbind()
        connection = null
        _items.value = emptyList()
    }

    private fun retryLater() {
        if (retriesLeft == 0) return
        retriesLeft--
        handler.postDelayed(rebind, RETRY_DELAY_MS)
    }

    private fun onItems(data: Bundle) {
        try {
            _items.value = LinuxTrayParser.parse(data)
        } catch (e: RuntimeException) {
            Log.w(TAG, "tray items not read: ${e.javaClass.simpleName}")
        }
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        val current = connection
        pw.println("user=${current?.userId} connected=${current?.service != null}")
        pw.println("items=${_items.value.map { it.id }}")
    }

    /** The service of one user. What arrives after it was replaced is dropped. */
    private inner class Connection(val userId: Int) : ServiceConnection {
        var service: Messenger? = null
            private set

        private val replies =
            Messenger(
                object : Handler(handler.looper) {
                    override fun handleMessage(msg: Message) {
                        if (isCurrent && msg.what == LinuxTrayContract.MSG_ITEMS) onItems(msg.data)
                    }
                }
            )

        private val isCurrent
            get() = connection === this

        fun bind(): Boolean =
            try {
                context.bindServiceAsUser(
                    Intent().setComponent(LinuxTrayContract.SERVICE),
                    this,
                    Context.BIND_AUTO_CREATE,
                    handler,
                    UserHandle.of(userId),
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "tray service of user $userId refused the binding")
                false
            }

        fun unbind() {
            send(Message.obtain(null, LinuxTrayContract.MSG_UNREGISTER))
            service = null
            try {
                context.unbindService(this)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "tray service of user $userId was never bound")
            }
        }

        fun sendAction(id: Int, action: LinuxTrayAction, argument: Int) {
            val message = Message.obtain(null, LinuxTrayContract.MSG_ACTION, id, action.code)
            message.data = Bundle().apply { putInt(LinuxTrayContract.KEY_ARGUMENT, argument) }
            send(message)
        }

        private fun send(message: Message) {
            message.replyTo = replies
            try {
                service?.send(message)
            } catch (e: RemoteException) {
                Log.w(TAG, "tray service of user $userId is gone")
            }
        }

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (!isCurrent) return
            retriesLeft = MAX_RETRIES
            service = Messenger(binder)
            send(Message.obtain(null, LinuxTrayContract.MSG_REGISTER))
        }

        // The system binds it again when the service comes back.
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            if (isCurrent) _items.value = emptyList()
        }

        // An update of the app, or too many crashes: only a new binding works.
        override fun onBindingDied(name: ComponentName) {
            if (!isCurrent) return
            this@LinuxTrayRepository.unbind()
            retryLater()
        }
    }

    private companion object {
        const val TAG = "LinuxTray"
        const val MAX_RETRIES = 6
        const val RETRY_DELAY_MS = 10_000L
    }
}
