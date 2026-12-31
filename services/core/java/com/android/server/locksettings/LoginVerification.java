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
 * Proof, good for a single user switch, that the login screen of a headless system user device
 * checked a user's credential right before switching to that user, so that user's keyguard does
 * not ask again.
 *
 * <p>The slot only moves forward, one step per owner, and anything unexpected empties it:
 * <ol>
 *   <li>{@link #onVerified}: {@link LockSettingsService} saw its own credential check match for
 *       the user, asked by the login screen app ({@code config_loginScreenPackage}).
 *   <li>{@link #arm}: the user switch from the login screen to exactly that user starts within
 *       {@link #WINDOW_MS} (UserController, inside system_server).
 *   <li>{@link #consume}: the keyguard of SystemUI skips the bouncer of that switch. It may ask
 *       more than once during the switch (keyguard re-enable and user switch callback); every
 *       answer is for that switch only.
 *   <li>{@link #finish}: UserController makes its own lock decision for that switch. A skipped or
 *       still armed switch leaves the slot DONE: a SystemUI that starts again right after the
 *       switch (a bar layout restart) still gets the same answer for that user until {@link
 *       #WINDOW_MS} after the check. Any other outcome empties the slot.
 * </ol>
 * Screen off, a strong auth requirement, a credential change, a stopped or removed user and any
 * other user switch empty the slot at once.
 * Nothing outside system_server can create, extend or re-arm the slot.
 */
final class LoginVerification {

    private static final String TAG = "LoginVerification";

    /**
     * How long a checked credential counts, from the check: for the switch to start, and for a
     * SystemUI restarted during or right after that switch to skip its keyguard.
     */
    static final long WINDOW_MS = 40_000;

    private enum State { NONE, VERIFIED, ARMED, SKIPPED, DONE }

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private State mState = State.NONE;

    @GuardedBy("mLock")
    private int mUserId = UserHandle.USER_NULL;

    @GuardedBy("mLock")
    private long mVerifiedAt;

    /** The login screen app checked {@code userId}'s credential, and it matched. */
    void onVerified(@UserIdInt int userId) {
        synchronized (mLock) {
            moveLocked(State.VERIFIED, userId, "credential matched");
            mVerifiedAt = SystemClock.elapsedRealtime();
        }
    }

    /**
     * A foreground switch from {@code fromUserId} to {@code userId} starts. Returns whether it is
     * the switch the last verification was for; any other switch empties the slot.
     */
    boolean arm(@UserIdInt int userId, @UserIdInt int fromUserId) {
        synchronized (mLock) {
            if (mState != State.VERIFIED || mUserId != userId) {
                clearLocked("switch to user " + userId + " without a verification for it");
                return false;
            }
            if (fromUserId != UserHandle.USER_SYSTEM) {
                clearLocked("switch from user " + fromUserId + ", not from the login screen");
                return false;
            }
            if (SystemClock.elapsedRealtime() - mVerifiedAt > WINDOW_MS) {
                clearLocked("verification expired");
                return false;
            }
            moveLocked(State.ARMED, userId, "switch from the login screen started");
            return true;
        }
    }

    /**
     * The keyguard asks to skip the bouncer of the switch to {@code userId}. True for the armed
     * switch, and again for the same switch until {@link #finish}: SystemUI's keyguard re-enable
     * and its user switch callback both ask while one switch runs. Once the switch is done, a
     * SystemUI that started again still gets true until {@link #WINDOW_MS} after the check.
     */
    boolean consume(@UserIdInt int userId) {
        synchronized (mLock) {
            if (mUserId != userId) {
                return false;
            }
            if (SystemClock.elapsedRealtime() - mVerifiedAt > WINDOW_MS) {
                clearLocked("verification expired");
                return false;
            }
            if (mState == State.SKIPPED || mState == State.DONE) {
                return true;
            }
            if (mState != State.ARMED) {
                return false;
            }
            moveLocked(State.SKIPPED, userId, "keyguard skipped the bouncer");
            return true;
        }
    }

    /**
     * UserController decides whether to lock for the switch to {@code userId}: true only when the
     * keyguard skipped this switch's bouncer. Then the slot is DONE for that user until
     * {@link #WINDOW_MS} after the check; otherwise it is empty.
     */
    boolean finish(@UserIdInt int userId) {
        synchronized (mLock) {
            // ARMED: the switch from the login screen to this user started, but no keyguard asked
            // yet. On a slow PC the user 0 SystemUI was restarting for the person's bar layout,
            // and the new one was not up when the before-switching observers timed out. ARMED is
            // the same proof as SKIPPED (consume() would have moved it there); locking here waited
            // for a keyguard still starting and, after 40 s, brought system_server down
            // (Chromebook 4, first boot after an update).
            final boolean isArmed = mState == State.ARMED
                    && SystemClock.elapsedRealtime() - mVerifiedAt <= WINDOW_MS;
            final boolean isSkipped = (mState == State.SKIPPED || isArmed) && mUserId == userId;
            if (isSkipped) {
                moveLocked(State.DONE, userId, "switch done without the bouncer");
            } else {
                clearLocked("switch done");
            }
            return isSkipped;
        }
    }

    /** Empties the slot. */
    void clear(String reason) {
        synchronized (mLock) {
            clearLocked(reason);
        }
    }

    /**
     * Empties the slot only when it is DONE: the keyguard really showed for a secure user after a
     * switch from the login screen finished (a dream or timeout lock that never goes through
     * PhoneWindowManager.lockNow). A slot still VERIFIED, ARMED or SKIPPED belongs to a switch in
     * progress, which the restarted SystemUI has yet to consume or complete.
     */
    void clearDone(String reason) {
        synchronized (mLock) {
            if (mState == State.DONE) {
                clearLocked(reason);
            }
        }
    }

    /** Empties the slot when it belongs to {@code userId}. */
    void clearFor(@UserIdInt int userId, String reason) {
        synchronized (mLock) {
            if (mUserId == userId) {
                clearLocked(reason);
            }
        }
    }

    @GuardedBy("mLock")
    private void clearLocked(String reason) {
        if (mState != State.NONE) {
            moveLocked(State.NONE, UserHandle.USER_NULL, reason);
        }
    }

    @GuardedBy("mLock")
    private void moveLocked(State state, @UserIdInt int userId, String reason) {
        Slog.i(TAG, mState + " -> " + state + ", user " + (state == State.NONE ? mUserId : userId)
                + ": " + reason);
        mState = state;
        mUserId = userId;
    }
}
