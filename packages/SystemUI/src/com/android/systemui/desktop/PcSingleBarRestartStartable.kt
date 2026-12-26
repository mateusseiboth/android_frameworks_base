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

package com.android.systemui.desktop

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.window.WindowContainerTransaction
import android.window.WindowOrganizer
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.settings.UserTracker
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * The status bar window and the shade are built once for the layout in use. When the user changes
 * the single bar setting, its classic layout, the separate panels, the auto hide of the top bar, or
 * the dock, SystemUI ends its process and the system starts it again with the new layout. The same
 * when another user, with another value, takes the screen: SystemUI starts on the login screen
 * (headless system user), before the person whose setting counts signs in. That restart happens
 * when the switch starts, still on the login screen (before-switching callback), so the new process
 * sees the same switch as the old one would have. After the restart it starts with that person's
 * value, so it does not loop.
 *
 * The taskbar's auto hide is followed live instead (PcSingleBarTaskbarStartable for the single
 * bar's status window, the shell's DisplayController for the maximize bounds): the taskbar's hide
 * button turns it on and off, and a restart showed the lock screen on every click (#298).
 *
 * The system font (Settings.Global pc_system_font, written by Settings > Display > Font) restarts
 * it too: a process reads the font map once, when it starts.
 *
 * A restart for a setting the person changed keeps the session unlocked: the lock settings service
 * records it (beginSystemUiRestart) only when it sees the session unlocked itself, and the next
 * process's keyguard takes it once, within a few seconds (consumeSystemUiRestart). Without it a PIN
 * user typed the PIN again for every layout change. The user switch restarts do not ask: there the
 * login verification decides.
 *
 * Only this process (user 0) restarts. SystemUI's instance for the current user runs only the
 * per-user startables (notification channels, communal widget host) and draws no window: the bars,
 * the shade, the keyguard and the wallpaper (ImageWallpaper is singleUser) all live here.
 */
@SysUISingleton
class PcSingleBarRestartStartable
@Inject
constructor(
    @Application private val context: Context,
    @Main private val handler: Handler,
    @Main private val mainExecutor: Executor,
    private val userTracker: UserTracker,
    private val lockPatternUtils: LockPatternUtils,
) : CoreStartable {

    override fun start() {
        val startedWith = layoutOfWindow()
        Log.i(TAG, "Started for user ${userTracker.userId} (current ${currentUser()}) with $startedWith")
        taskbarAutoHide = PcBarSettings.isTaskbarAutoHide(context)
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    if (layout() != startedWith) return restartForSetting()
                    taskbarAutoHide = PcBarSettings.isTaskbarAutoHide(context)
                }
            }
        listOf(
                PcSingleBar.SETTING,
                PcBarSettings.CLASSIC_BAR,
                PcBarSettings.TASKBAR_AUTO_HIDE,
                PcBarSettings.TOP_BAR_AUTO_HIDE,
                PcBarSettings.DOCK,
                PcBarSettings.SEPARATE_SHADE,
                PcBarSettings.FLOATING,
                PcBarSettings.ATTACH_MAXIMIZED,
                PcBarSettings.TASKBAR_SIZE,
            )
            .forEach {
                context.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(it),
                    false,
                    observer,
                    UserHandle.USER_ALL,
                )
            }
        observeDisplayTaskbarSizes()
        val fontStartedWith = systemFont()
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(SYSTEM_FONT),
            false,
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    if (systemFont() == fontStartedWith) return
                    restartForSetting()
                }
            },
        )
        // UserTracker keeps its callbacks weakly: this one lives in a field.
        userCallback =
            object : UserTracker.Callback {
                /**
                 * Before the switch decides anything; the layout read is [newUser]'s. From the
                 * login screen the restart has to happen now, while user 0's keyguard is still
                 * disabled: the new process takes the keyguard's state (disabled) from the system,
                 * and the login verification (LoginVerification in system_server) still counts
                 * for this switch. Restarting after it (onUserChanged) showed a second keyguard.
                 * The switch is not told to go on: it waits for this process to end, or its own
                 * timeout, and goes on with the new process.
                 */
                override fun onBeforeUserSwitching(newUser: Int, resultCallback: Runnable) {
                    Log.i(TAG, "Switching to user $newUser, started with $startedWith")
                    if (isLayoutOf(newUser, startedWith)) return resultCallback.run()
                    restart()
                }

                override fun onUserChanged(newUser: Int, userContext: Context) {
                    restartIfNotLayoutOfCurrentUser(startedWith, "user changed to $newUser")
                }
            }
        userTracker.addCallback(userCallback!!, mainExecutor)
        observeUnlockedUsers(startedWith)
    }

    /**
     * Safety net (#531): the switch callbacks are the only thing that moves this process to the
     * person's layout, and a process that did not get them (it started while the switch was
     * already going) would keep the login screen's layout for the whole session, with the
     * person's options saved but not applied. A person's storage unlocks after every sign in, so
     * each unlock checks once more that the options in use are those of the user who has the
     * screen now. The check reads the current user's value, so a background user that unlocks
     * never restarts it.
     */
    private fun observeUnlockedUsers(startedWith: List<Any>) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // The person has signed in by now: keep the session unlocked across the
                    // restart, as for a setting they changed, or they would type the PIN again.
                    restartIfNotLayoutOfCurrentUser(startedWith, "user unlocked", ::restartForSetting)
                }
            }
        context.registerReceiverForAllUsers(
            receiver,
            IntentFilter(Intent.ACTION_USER_UNLOCKED),
            null,
            handler,
        )
        // The unlock broadcast is not sticky: a process that started after the person's storage
        // unlocked (the restart of the user switch itself, or a SystemUI that crashed) never
        // hears it and would keep the defaults it read before the person's settings could be read.
        handler.post {
            val user = currentUser()
            if (user == UserHandle.USER_SYSTEM) return@post
            if (context.getSystemService(UserManager::class.java)?.isUserUnlocked(user) != true) {
                return@post
            }
            restartIfNotLayoutOfCurrentUser(startedWith, "started after user $user unlocked", ::restartForSetting)
        }
    }

    private fun restartIfNotLayoutOfCurrentUser(
        startedWith: List<Any>,
        reason: String,
        restartNow: () -> Unit = ::restart,
    ) {
        if (isLayoutOf(UserHandle.USER_CURRENT, startedWith)) return
        Log.i(TAG, "Restart, $reason: current ${currentUser()} has ${layout()}, started with $startedWith")
        restartNow()
    }

    private fun currentUser(): Int = ActivityManager.getCurrentUser()

    /**
     * A display's own taskbar size ([PcBarSettings.displayOptionKey]) shapes that display's status
     * window and the shell's maximize bounds there, which read it when they are made: a change for
     * a display connected now restarts too (#486). The built-in display's is the plain setting, in
     * [layout].
     */
    private fun observeDisplayTaskbarSizes() {
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(
                    selfChange: Boolean,
                    uris: Collection<Uri>,
                    flags: Int,
                    user: UserHandle,
                ) {
                    if (user.identifier != userTracker.userId) return
                    if (uris.none(::isConnectedDisplaySize)) return
                    restartForSetting()
                }
            }
        context.contentResolver.registerContentObserver(
            Settings.Secure.CONTENT_URI,
            true,
            observer,
            UserHandle.USER_ALL,
        )
    }

    private fun isConnectedDisplaySize(uri: Uri): Boolean {
        val key = uri.lastPathSegment ?: return false
        val name = PcBarSettings.TASKBAR_SIZE
        if (key == name || !PcBarSettings.isDisplayOptionKey(key, name)) return false
        val displays =
            context.getSystemService(DisplayManager::class.java)?.displays ?: return false
        return displays.any { PcBarSettings.displayOptionKey(context, name, it.displayId) == key }
    }

    /**
     * The options that shape the bar's window: the single bar, its classic layout, the auto hide
     * of the top bar, the dock, the floating bar and the taskbar's size (the shell's maximize
     * bounds follow the taskbar's height).
     */
    /**
     * The layout this process draws: the status bar window keeps the single bar and top bar auto
     * hide values it was made with, which can be user 0's when SystemUI started on the login
     * screen and this startable only ran after the switch to the person (#531: a single bar
     * person got a top bar window around single bar contents until the next restart).
     */
    private fun layoutOfWindow(): List<Any> {
        val read = layout()
        val (singleBar, topBarAutoHide) = PcSingleBar.windowMadeWith ?: return read
        return read.toMutableList().also {
            it[0] = singleBar
            it[2] = topBarAutoHide
        }
    }

    private fun layout(user: Int = UserHandle.USER_CURRENT) =
        listOf(
            PcSingleBar.isEnabled(context, user),
            PcBarSettings.isClassicBar(context, user),
            PcBarSettings.isTopBarAutoHide(context, user),
            PcBarSettings.isDock(context, user),
            PcBarSettings.isSeparateShade(context, user),
            PcBarSettings.isFloatingEnabled(context, user),
            PcBarSettings.isAttachMaximized(context, user),
            PcBarSettings.readTaskbarSize(context, user),
        )

    /**
     * The taskbar's auto hide as this process follows it now (PcSingleBarTaskbarStartable, the
     * shell's DisplayController): it changes without a restart.
     */
    private var taskbarAutoHide = false

    /**
     * Whether [user]'s options are those this process shows: [layout] as it started, and the
     * taskbar's auto hide as it is now. The live followers read the current user's value only when
     * the setting changes, so another user with another value still restarts the process.
     */
    private fun isLayoutOf(user: Int, startedWith: List<Any>) =
        layout(user) == startedWith &&
            PcBarSettings.isTaskbarAutoHide(context, user) == taskbarAutoHide

    private fun systemFont(): String? =
        Settings.Global.getString(context.contentResolver, SYSTEM_FONT)

    private var userCallback: UserTracker.Callback? = null

    private var isRestarting = false

    /**
     * A bar layout or font change made in this session: the next process starts with the session
     * unlocked when the lock settings service sees it unlocked now (screen on, keyguard not shown,
     * no user switch). Otherwise it starts with the keyguard, as any SystemUI that starts does.
     */
    private fun restartForSetting() {
        if (isRestarting) return
        val user = userTracker.userId
        val isKept =
            try {
                lockPatternUtils.beginSystemUiRestart(user)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Restart without keeping the session unlocked", e)
                false
            }
        Log.i(TAG, "Restart for a setting change, user $user unlocked after it: $isKept")
        restart()
    }

    /**
     * Ends the process; the system starts SystemUI again. The desktop's desks are root tasks the
     * shell (in this process) created, and the window manager removes them, with every app window
     * in them, when their organizer dies: the apps closed and the new shell restored them on its
     * desk from its saved state, so the taskbar showed them open while they could not come back.
     * The app windows move out of the desks first, freeform where they are, and stay open; the next
     * shell puts them back on its desk (DesktopTasksController.adoptParkedDesktopTasks).
     */
    private fun restart() {
        if (isRestarting) return
        isRestarting = true
        val parked = parkDesktopTasks()
        // The window manager applies the move before this process ends.
        handler.postDelayed({ Process.killProcess(Process.myPid()) }, if (parked) PARK_DELAY_MS else 0)
    }

    private fun parkDesktopTasks(): Boolean {
        val tasks =
            try {
                ActivityTaskManager.getInstance().getTasks(Int.MAX_VALUE)
            } catch (e: RuntimeException) {
                Log.w(TAG, "No tasks to keep open", e)
                return false
            }
        val wct = WindowContainerTransaction()
        var count = 0
        // Bottom first, each to the top: the windows keep their order.
        for (task in tasks.asReversed()) {
            val config = task.configuration.windowConfiguration
            if (config.windowingMode != WindowConfiguration.WINDOWING_MODE_FREEFORM) continue
            if (task.parentTaskId == ActivityTaskManager.INVALID_TASK_ID) continue
            val bounds = Rect(config.bounds)
            // Minimized windows stay behind, out of sight.
            wct.reparent(task.token, null, task.isVisible)
            wct.setWindowingMode(task.token, WindowConfiguration.WINDOWING_MODE_FREEFORM)
            wct.setBounds(task.token, bounds)
            count++
        }
        if (count == 0) return false
        return try {
            WindowOrganizer().applyTransaction(wct)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Desktop windows not kept open", e)
            false
        }
    }

    private companion object {
        const val TAG = "PcSingleBarRestart"
        const val SYSTEM_FONT = "pc_system_font"
        const val PARK_DELAY_MS = 400L
    }
}
