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

package com.android.server.locksettings;

import android.annotation.UserIdInt;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;

/**
 * Keeps an unlocked session unlocked across a restart SystemUI asks for itself: a PC's bar layout
 * or system font change ends SystemUI's process so the next one builds its windows again. Without
 * it, the next SystemUI starts locked and the person types the PIN again for a settings change.
 *
 * <p>One record at most, short-lived and good for one SystemUI process:
 * <ol>
 *   <li>{@link #begin}: SystemUI (only its own uid, checked by {@link LockSettingsService}) is
 *       about to end its process while the current user's session is unlocked: screen on, keyguard
 *       not shown, no strong auth required, no user switch running. {@link LockSettingsService}
 *       checks all of that itself before it calls this; the caller's word is not taken.
 *   <li>{@link #consume}: the keyguard of the next SystemUI process asks at start whether it may
 *       skip the lock screen of that user. The first process that asks, other than the one that
 *       began the record, owns the answer; it may ask again (the keyguard and the scene framework
 *       both ask) until the record expires. No other process ever gets true.
 * </ol>
 * The record expires {@link #WINDOW_MS} after {@link #begin}. Screen off, a lock request, a
 * keyguard really shown, a strong auth requirement, a credential change, a stopped or removed user
 * and any user switch empty it at once. Nothing outside system_server can extend or renew it.
 */
final class SystemUiRestartContinuation {

    private static final String TAG = "SystemUiRestart";

    /** How long the record waits for the next SystemUI to ask, from {@link #begin}. */
    static final long WINDOW_MS = 10_000;

    private static final int NO_PID = 0;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private int mUserId = UserHandle.USER_NULL;

    /** The process that is ending: it never gets the answer it asked for. */
    @GuardedBy("mLock")
    private int mEndingPid = NO_PID;

    /** The first new SystemUI process that asked; {@link #NO_PID} until one does. */
    @GuardedBy("mLock")
    private int mOwnerPid = NO_PID;

    @GuardedBy("mLock")
    private long mBegunAt;

    /** A foreground user switch runs: from its start until its lock decision. */
    @GuardedBy("mLock")
    private boolean mIsSwitching;

    /**
     * SystemUI process {@code pid} ends itself while {@code userId}'s session is unlocked. Returns
     * whether the record was made: never while a user switch runs.
     */
    boolean begin(@UserIdInt int userId, int pid) {
        synchronized (mLock) {
            if (mIsSwitching) {
                clearLocked("user switch running");
                return false;
            }
            mUserId = userId;
            mEndingPid = pid;
            mOwnerPid = NO_PID;
            mBegunAt = SystemClock.elapsedRealtime();
            Slog.i(TAG, "SystemUI " + pid + " restarts with user " + userId + " unlocked");
            return true;
        }
    }

    /** Whether the SystemUI process {@code pid} may skip the lock screen of {@code userId}. */
    boolean consume(@UserIdInt int userId, int pid) {
        synchronized (mLock) {
            if (mUserId == UserHandle.USER_NULL || mUserId != userId || pid == mEndingPid) {
                return false;
            }
            if (SystemClock.elapsedRealtime() - mBegunAt > WINDOW_MS) {
                clearLocked("expired");
                return false;
            }
            if (mOwnerPid == NO_PID) {
                mOwnerPid = pid;
                Slog.i(TAG, "SystemUI " + pid + " starts with user " + userId + " unlocked");
            }
            return mOwnerPid == pid;
        }
    }

    /** A foreground user switch starts: no record survives it, and none is made until it ends. */
    void onSwitchStarted() {
        synchronized (mLock) {
            mIsSwitching = true;
            clearLocked("user switch");
        }
    }

    /** The user switch made its lock decision. */
    void onSwitchDecided() {
        synchronized (mLock) {
            mIsSwitching = false;
        }
    }

    /** Empties the record. */
    void clear(String reason) {
        synchronized (mLock) {
            clearLocked(reason);
        }
    }

    /** Empties the record when it belongs to {@code userId}. */
    void clearFor(@UserIdInt int userId, String reason) {
        synchronized (mLock) {
            if (mUserId == userId) {
                clearLocked(reason);
            }
        }
    }

    @GuardedBy("mLock")
    private void clearLocked(String reason) {
        if (mUserId == UserHandle.USER_NULL) {
            return;
        }
        Slog.i(TAG, "Record for user " + mUserId + " ended: " + reason);
        mUserId = UserHandle.USER_NULL;
        mEndingPid = NO_PID;
        mOwnerPid = NO_PID;
    }
}
