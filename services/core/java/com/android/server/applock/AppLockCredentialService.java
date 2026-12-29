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

package com.android.server.applock;

import static com.android.internal.app.IAppLockCredentialService.MIN_PASSWORD_LENGTH;
import static com.android.internal.app.IAppLockCredentialService.RELOCK_ON_SCREEN_OFF_ONLY;
import static com.android.internal.app.IAppLockCredentialService.RESULT_OK;
import static com.android.internal.app.IAppLockCredentialService.RESULT_TOO_SHORT;
import static com.android.internal.app.IAppLockCredentialService.RESULT_WRONG;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.Context;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.Environment;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.security.Scrypt;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.SparseArray;
import android.util.Xml;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.IAppLockCredentialService;
import com.android.internal.util.DumpUtils;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.LocalServices;
import com.android.server.SystemService;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Keeps the App Lock password of each user: a credential of its own, separate from the screen lock.
 *
 * <p>Only a scrypt hash and its salt are stored, in {@code /data/system/users/<user>/}, which
 * only system_server reads. From the fifth wrong password in a row each try waits, starting at 30
 * seconds and doubling up to an hour; the count survives a restart, and a pending wait starts again
 * from the boot (elapsed time, so the clock cannot shorten it).
 *
 * <p>The same file keeps how long an app stays unlocked after it leaves the screen, which
 * {@link com.android.server.am.AppLockLocalService} reads through
 * {@link AppLockCredentialInternal}.
 */
public final class AppLockCredentialService extends SystemService {
    private static final String TAG = "AppLockCredential";

    public static final String SERVICE_NAME = "app_lock_credential";

    private static final String FILE_NAME = "app_lock_credential.xml";
    private static final String TAG_ROOT = "app-lock";
    private static final String ATTR_VERSION = "version";
    private static final String ATTR_SALT = "salt";
    private static final String ATTR_HASH = "hash";
    private static final String ATTR_SCRYPT_LOG_N = "scrypt-log-n";
    private static final String ATTR_SCRYPT_R = "scrypt-r";
    private static final String ATTR_SCRYPT_P = "scrypt-p";
    private static final String ATTR_FAILURES = "failures";
    private static final String ATTR_RELOCK_DELAY_MS = "relock-delay-ms";
    private static final int VERSION = 1;

    // 16 MiB and well under a second on old CPUs; only run when a password is typed.
    private static final int SCRYPT_LOG_N = 14;
    private static final int SCRYPT_R = 8;
    private static final int SCRYPT_P = 1;
    private static final int HASH_LENGTH = 32;
    private static final int SALT_LENGTH = 16;

    private static final int FREE_ATTEMPTS = 4;
    private static final long FIRST_LOCKOUT_MS = 30_000L;
    private static final long MAX_LOCKOUT_MS = 60 * 60_000L;

    /** AOSP's grace period after an app leaves the screen. */
    @VisibleForTesting
    static final long DEFAULT_RELOCK_DELAY_MS = 5_000L;
    private static final long MAX_RELOCK_DELAY_MS = 60 * 60_000L;

    private final Object mLock = new Object();
    // Serializes password checks, so tries made at the same time cannot slip past the count.
    private final Object mCheckLock = new Object();
    // Serializes file writes, which happen outside mLock.
    private final Object mFileLock = new Object();

    @GuardedBy("mLock")
    private final SparseArray<UserState> mUsers = new SparseArray<>();

    private final SecureRandom mRandom = new SecureRandom();

    public AppLockCredentialService(@NonNull Context context) {
        super(context);
    }

    @Override
    public void onStart() {
        publishBinderService(SERVICE_NAME, new BinderService());
        publishLocalService(AppLockCredentialInternal.class, new LocalService());
    }

    @Override
    public void onUserStarting(@NonNull TargetUser user) {
        // Read the file now, so the reads made under other services' locks never touch the disk.
        synchronized (mLock) {
            getUserStateLocked(user.getUserIdentifier());
        }
    }

    // ---- State -------------------------------------------------------------------------------

    private static final class UserState {
        @Nullable byte[] salt;
        @Nullable byte[] hash;
        int scryptLogN = SCRYPT_LOG_N;
        int scryptR = SCRYPT_R;
        int scryptP = SCRYPT_P;
        int failures;
        long lockoutEndElapsedMs;
        long relockDelayMs = DEFAULT_RELOCK_DELAY_MS;

        boolean hasPassword() {
            return hash != null && salt != null;
        }

        UserState copy() {
            final UserState copy = new UserState();
            copy.salt = salt == null ? null : salt.clone();
            copy.hash = hash == null ? null : hash.clone();
            copy.scryptLogN = scryptLogN;
            copy.scryptR = scryptR;
            copy.scryptP = scryptP;
            copy.failures = failures;
            copy.lockoutEndElapsedMs = lockoutEndElapsedMs;
            copy.relockDelayMs = relockDelayMs;
            return copy;
        }
    }

    @GuardedBy("mLock")
    @NonNull
    private UserState getUserStateLocked(@UserIdInt int userId) {
        UserState state = mUsers.get(userId);
        if (state == null) {
            state = readUserState(userId);
            mUsers.put(userId, state);
        }
        return state;
    }

    /** The state if it was read already; never touches the disk. */
    @GuardedBy("mLock")
    @Nullable
    private UserState peekUserStateLocked(@UserIdInt int userId) {
        return mUsers.get(userId);
    }

    @VisibleForTesting
    static long getLockoutMs(int failures) {
        if (failures <= FREE_ATTEMPTS) {
            return 0;
        }
        final int doublings = Math.min(failures - FREE_ATTEMPTS - 1, 7);
        return Math.min(FIRST_LOCKOUT_MS << doublings, MAX_LOCKOUT_MS);
    }

    @GuardedBy("mLock")
    private static long getLockoutRemainingLocked(@NonNull UserState state) {
        return Math.max(0, state.lockoutEndElapsedMs - SystemClock.elapsedRealtime());
    }

    // ---- Operations ----------------------------------------------------------------------------

    private long checkPassword(@UserIdInt int userId, @Nullable byte[] password) {
        synchronized (mCheckLock) {
            final byte[] salt;
            final byte[] hash;
            final int logN;
            final int r;
            final int p;
            synchronized (mLock) {
                final UserState state = getUserStateLocked(userId);
                if (!state.hasPassword()) {
                    return RESULT_WRONG;
                }
                final long wait = getLockoutRemainingLocked(state);
                if (wait > 0) {
                    return wait;
                }
                salt = state.salt;
                hash = state.hash;
                logN = state.scryptLogN;
                r = state.scryptR;
                p = state.scryptP;
            }
            final byte[] computed = password == null ? null : scrypt(password, salt, logN, r, p);
            final boolean matches = computed != null && MessageDigest.isEqual(computed, hash);
            if (computed != null) {
                Arrays.fill(computed, (byte) 0);
            }
            final long result;
            synchronized (mLock) {
                final UserState state = getUserStateLocked(userId);
                if (matches) {
                    if (state.failures == 0) {
                        return RESULT_OK;
                    }
                    state.failures = 0;
                    state.lockoutEndElapsedMs = 0;
                    result = RESULT_OK;
                } else {
                    state.failures++;
                    final long lockout = getLockoutMs(state.failures);
                    state.lockoutEndElapsedMs = lockout > 0
                            ? SystemClock.elapsedRealtime() + lockout : 0;
                    result = lockout > 0 ? lockout : RESULT_WRONG;
                }
            }
            writeUserState(userId);
            return result;
        }
    }

    private long setPassword(@UserIdInt int userId, @Nullable byte[] currentPassword,
            @Nullable byte[] newPassword) {
        if (newPassword == null || newPassword.length < MIN_PASSWORD_LENGTH) {
            return RESULT_TOO_SHORT;
        }
        final boolean hasPassword;
        synchronized (mLock) {
            hasPassword = getUserStateLocked(userId).hasPassword();
        }
        if (hasPassword) {
            final long check = checkPassword(userId, currentPassword);
            if (check != RESULT_OK) {
                return check;
            }
        }
        final byte[] salt = new byte[SALT_LENGTH];
        mRandom.nextBytes(salt);
        final byte[] hash = scrypt(newPassword, salt, SCRYPT_LOG_N, SCRYPT_R, SCRYPT_P);
        synchronized (mLock) {
            final UserState state = getUserStateLocked(userId);
            state.salt = salt;
            state.hash = hash;
            state.scryptLogN = SCRYPT_LOG_N;
            state.scryptR = SCRYPT_R;
            state.scryptP = SCRYPT_P;
            state.failures = 0;
            state.lockoutEndElapsedMs = 0;
        }
        writeUserState(userId);
        Slog.i(TAG, "App Lock password set for user " + userId);
        return RESULT_OK;
    }

    private long removePassword(@UserIdInt int userId, @Nullable byte[] currentPassword) {
        final long check = checkPassword(userId, currentPassword);
        if (check != RESULT_OK) {
            return check;
        }
        clearPassword(userId);
        return RESULT_OK;
    }

    private void clearPassword(@UserIdInt int userId) {
        synchronized (mLock) {
            final UserState state = getUserStateLocked(userId);
            state.salt = null;
            state.hash = null;
            state.failures = 0;
            state.lockoutEndElapsedMs = 0;
            state.relockDelayMs = DEFAULT_RELOCK_DELAY_MS;
        }
        writeUserState(userId);
        Slog.i(TAG, "App Lock password removed for user " + userId);
        // App Lock stays on only for apps the screen lock can still protect.
        final PackageManagerInternal pmInternal =
                LocalServices.getService(PackageManagerInternal.class);
        if (pmInternal != null) {
            pmInternal.reportLockCredentialChanged(userId);
        }
    }

    private void setRelockDelayMs(@UserIdInt int userId, long delayMs) {
        if (delayMs != RELOCK_ON_SCREEN_OFF_ONLY
                && (delayMs < 0 || delayMs > MAX_RELOCK_DELAY_MS)) {
            throw new IllegalArgumentException("Invalid relock delay: " + delayMs);
        }
        synchronized (mLock) {
            getUserStateLocked(userId).relockDelayMs = delayMs;
        }
        writeUserState(userId);
    }

    @NonNull
    private static byte[] scrypt(@NonNull byte[] password, @NonNull byte[] salt, int logN, int r,
            int p) {
        return new Scrypt().scrypt(password, salt, 1 << logN, r, p, HASH_LENGTH);
    }

    // ---- File ----------------------------------------------------------------------------------

    @NonNull
    private static AtomicFile getUserFile(@UserIdInt int userId) {
        return new AtomicFile(new File(Environment.getUserSystemDirectory(userId), FILE_NAME));
    }

    @NonNull
    private UserState readUserState(@UserIdInt int userId) {
        final UserState state = new UserState();
        try (FileInputStream in = getUserFile(userId).openRead()) {
            final TypedXmlPullParser parser = Xml.resolvePullParser(in);
            int type;
            while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
                if (type != XmlPullParser.START_TAG || !TAG_ROOT.equals(parser.getName())) {
                    continue;
                }
                state.salt = parser.getAttributeBytesHex(null, ATTR_SALT, null);
                state.hash = parser.getAttributeBytesHex(null, ATTR_HASH, null);
                state.scryptLogN = parser.getAttributeInt(null, ATTR_SCRYPT_LOG_N, SCRYPT_LOG_N);
                state.scryptR = parser.getAttributeInt(null, ATTR_SCRYPT_R, SCRYPT_R);
                state.scryptP = parser.getAttributeInt(null, ATTR_SCRYPT_P, SCRYPT_P);
                state.failures = parser.getAttributeInt(null, ATTR_FAILURES, 0);
                state.relockDelayMs = parser.getAttributeLong(null, ATTR_RELOCK_DELAY_MS,
                        DEFAULT_RELOCK_DELAY_MS);
                break;
            }
        } catch (FileNotFoundException e) {
            return state;
        } catch (IOException | XmlPullParserException e) {
            Slog.e(TAG, "Could not read the App Lock password of user " + userId, e);
        }
        // A wait that was running when the device restarted starts again from the boot.
        final long lockout = getLockoutMs(state.failures);
        state.lockoutEndElapsedMs = lockout > 0 ? SystemClock.elapsedRealtime() + lockout : 0;
        return state;
    }

    private void writeUserState(@UserIdInt int userId) {
        synchronized (mFileLock) {
            final UserState state;
            synchronized (mLock) {
                state = getUserStateLocked(userId).copy();
            }
            final AtomicFile file = getUserFile(userId);
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                final TypedXmlSerializer serializer = Xml.resolveSerializer(out);
                serializer.startDocument(null, true);
                serializer.startTag(null, TAG_ROOT);
                serializer.attributeInt(null, ATTR_VERSION, VERSION);
                if (state.hasPassword()) {
                    serializer.attributeBytesHex(null, ATTR_SALT, state.salt);
                    serializer.attributeBytesHex(null, ATTR_HASH, state.hash);
                    serializer.attributeInt(null, ATTR_SCRYPT_LOG_N, state.scryptLogN);
                    serializer.attributeInt(null, ATTR_SCRYPT_R, state.scryptR);
                    serializer.attributeInt(null, ATTR_SCRYPT_P, state.scryptP);
                }
                serializer.attributeInt(null, ATTR_FAILURES, state.failures);
                serializer.attributeLong(null, ATTR_RELOCK_DELAY_MS, state.relockDelayMs);
                serializer.endTag(null, TAG_ROOT);
                serializer.endDocument();
                file.finishWrite(out);
            } catch (IOException e) {
                Slog.e(TAG, "Could not write the App Lock password of user " + userId, e);
                file.failWrite(out);
            }
        }
    }

    // ---- Interfaces ----------------------------------------------------------------------------

    private static void enforceSystemCaller() {
        if (UserHandle.getAppId(Binder.getCallingUid()) != Process.SYSTEM_UID) {
            throw new SecurityException("Only the system may use the App Lock password");
        }
    }

    private final class BinderService extends IAppLockCredentialService.Stub {
        @Override
        public boolean hasPassword(int userId) {
            enforceSystemCaller();
            synchronized (mLock) {
                return getUserStateLocked(userId).hasPassword();
            }
        }

        @Override
        public long setPassword(int userId, byte[] currentPassword, byte[] newPassword) {
            enforceSystemCaller();
            final long token = Binder.clearCallingIdentity();
            try {
                return AppLockCredentialService.this.setPassword(userId, currentPassword,
                        newPassword);
            } finally {
                Binder.restoreCallingIdentity(token);
                zero(currentPassword);
                zero(newPassword);
            }
        }

        @Override
        public long removePassword(int userId, byte[] currentPassword) {
            enforceSystemCaller();
            final long token = Binder.clearCallingIdentity();
            try {
                return AppLockCredentialService.this.removePassword(userId, currentPassword);
            } finally {
                Binder.restoreCallingIdentity(token);
                zero(currentPassword);
            }
        }

        @Override
        public void resetForgottenPassword(int userId) {
            enforceSystemCaller();
            final long token = Binder.clearCallingIdentity();
            try {
                Slog.i(TAG, "Forgotten App Lock password reset for user " + userId);
                clearPassword(userId);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public long checkPassword(int userId, byte[] password) {
            enforceSystemCaller();
            try {
                return AppLockCredentialService.this.checkPassword(userId, password);
            } finally {
                zero(password);
            }
        }

        @Override
        public long getLockoutRemainingMs(int userId) {
            enforceSystemCaller();
            synchronized (mLock) {
                return getLockoutRemainingLocked(getUserStateLocked(userId));
            }
        }

        @Override
        public long getRelockDelayMs(int userId) {
            enforceSystemCaller();
            synchronized (mLock) {
                return getUserStateLocked(userId).relockDelayMs;
            }
        }

        @Override
        public void setRelockDelayMs(int userId, long delayMs) {
            enforceSystemCaller();
            AppLockCredentialService.this.setRelockDelayMs(userId, delayMs);
        }

        @Override
        protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
            if (!DumpUtils.checkDumpPermission(getContext(), TAG, pw)) {
                return;
            }
            synchronized (mLock) {
                for (int i = 0; i < mUsers.size(); i++) {
                    final UserState state = mUsers.valueAt(i);
                    pw.println("user " + mUsers.keyAt(i) + ": password=" + state.hasPassword()
                            + " failures=" + state.failures
                            + " lockoutRemainingMs=" + getLockoutRemainingLocked(state)
                            + " relockDelayMs=" + state.relockDelayMs);
                }
            }
        }
    }

    private final class LocalService implements AppLockCredentialInternal {
        @Override
        public boolean hasPassword(int userId) {
            synchronized (mLock) {
                return getUserStateLocked(userId).hasPassword();
            }
        }

        @Override
        public long getRelockDelayMs(int userId) {
            synchronized (mLock) {
                final UserState state = peekUserStateLocked(userId);
                return state == null ? DEFAULT_RELOCK_DELAY_MS : state.relockDelayMs;
            }
        }
    }

    private static void zero(@Nullable byte[] bytes) {
        if (bytes != null) {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
