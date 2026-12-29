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

package com.android.internal.app;

/**
 * The App Lock password: a credential of its own, separate from the screen lock, that
 * {@link LockedAppActivity} asks for when the user has set one. Only the system uid may call it.
 *
 * <p>The calls that check a password return {@link #RESULT_OK}, {@link #RESULT_WRONG}, or a
 * positive number of milliseconds to wait before the next try (too many wrong passwords in a row).
 *
 * {@hide}
 */
interface IAppLockCredentialService {
    const long RESULT_OK = 0;
    const long RESULT_WRONG = -1;
    /** The new password is shorter than {@link #MIN_PASSWORD_LENGTH}. */
    const long RESULT_TOO_SHORT = -2;

    /** Shortest password, in UTF-8 bytes (a 4 digit PIN works). */
    const int MIN_PASSWORD_LENGTH = 4;

    /** The delay that relocks an app only when the screen turns off or the device locks. */
    const long RELOCK_ON_SCREEN_OFF_ONLY = -1;

    boolean hasPassword(int userId);

    /**
     * Sets the password. When one is already set, {@code currentPassword} must match it.
     */
    long setPassword(int userId, in byte[] currentPassword, in byte[] newPassword);

    /** Removes the password; {@code currentPassword} must match it. */
    long removePassword(int userId, in byte[] currentPassword);

    /**
     * Removes a forgotten password. The caller must have confirmed the user's screen lock first
     * (Settings does, with KeyguardManager's confirm credential screen).
     */
    void resetForgottenPassword(int userId);

    long checkPassword(int userId, in byte[] password);

    /** Milliseconds left before a password may be tried again, 0 when it may be tried now. */
    long getLockoutRemainingMs(int userId);

    /**
     * How long an app stays unlocked after it leaves the screen, in milliseconds, or
     * {@link #RELOCK_ON_SCREEN_OFF_ONLY}.
     */
    long getRelockDelayMs(int userId);

    void setRelockDelayMs(int userId, long delayMs);
}
