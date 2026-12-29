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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.util.Slog;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.internal.R;
import com.android.internal.os.BackgroundThread;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The App Lock password prompt: what {@link LockedAppActivity} shows instead of the screen
 * lock's {@code BiometricPrompt} when the user has set an App Lock password (Settings > Privacy >
 * App lock).
 * The password is checked by the {@code app_lock_credential} service on a background thread (the
 * hash is slow on purpose), and a wait after too many wrong passwords shows as a countdown.
 *
 * @hide
 */
final class AppLockPasswordDialog {
    private static final String TAG = "AppLockPasswordDialog";
    private static final String SERVICE_NAME = "app_lock_credential";

    /** What the dialog reports back to its activity. */
    interface Callback {
        /** The password was right; the dialog is already dismissed. */
        void onPasswordAccepted();

        /** The person closed the dialog without unlocking. */
        void onPasswordCancelled();
    }

    private final Activity mActivity;
    private final int mUserId;
    private final Callback mCallback;
    private final IAppLockCredentialService mService;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mCountdown = this::updateLockout;

    private AlertDialog mDialog;
    private EditText mField;
    private TextView mStatus;
    private long mLockoutEndUptimeMs;
    private boolean mIsChecking;
    private boolean mIsDone;

    @Nullable
    private static IAppLockCredentialService getService() {
        return IAppLockCredentialService.Stub.asInterface(ServiceManager.getService(SERVICE_NAME));
    }

    /** Whether the user has set an App Lock password, so this dialog replaces the screen lock. */
    static boolean hasPassword(int userId) {
        final IAppLockCredentialService service = getService();
        try {
            return service != null && service.hasPassword(userId);
        } catch (RemoteException e) {
            Slog.w(TAG, "Could not ask for the App Lock password", e);
            return false;
        }
    }

    AppLockPasswordDialog(@NonNull Activity activity, int userId, @NonNull Callback callback) {
        mActivity = activity;
        mUserId = userId;
        mCallback = callback;
        mService = getService();
    }

    void show(@NonNull CharSequence title, @Nullable Drawable icon, boolean isUninstall) {
        final int padding = dp(24);
        final LinearLayout content = new LinearLayout(mActivity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, dp(8), padding, 0);

        mField = new EditText(mActivity);
        mField.setHint(R.string.app_lock_password_hint);
        mField.setSingleLine(true);
        mField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        mField.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        mField.setOnEditorActionListener((view, actionId, event) -> {
            onSubmit();
            return true;
        });
        content.addView(mField, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        mStatus = new TextView(mActivity);
        mStatus.setGravity(Gravity.START);
        mStatus.setPadding(0, dp(8), 0, 0);
        content.addView(mStatus, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        mDialog = new AlertDialog.Builder(mActivity,
                        R.style.Theme_DeviceDefault_Dialog_Alert_DayNight)
                .setTitle(title)
                .setIcon(icon)
                .setMessage(isUninstall ? R.string.app_lock_password_uninstall_message
                        : R.string.app_lock_password_message)
                .setView(content)
                .setPositiveButton(isUninstall ? R.string.app_lock_password_uninstall
                        : R.string.app_lock_password_unlock, null)
                .setNegativeButton(android.R.string.cancel, null)
                .setOnCancelListener(dialog -> onCancelled())
                .create();
        mDialog.setCanceledOnTouchOutside(false);
        mDialog.setOnShowListener(dialog -> {
            // Set here so a tap checks the password without closing the dialog.
            mDialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> onSubmit());
            mDialog.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener(v -> {
                mDialog.dismiss();
                onCancelled();
            });
            mField.requestFocus();
        });
        mDialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        mDialog.show();
        startLockout(getLockoutRemainingMs());
    }

    void dismiss() {
        mIsDone = true;
        mHandler.removeCallbacks(mCountdown);
        if (mDialog != null && mDialog.isShowing()) {
            mDialog.dismiss();
        }
    }

    private void onCancelled() {
        if (mIsDone) {
            return;
        }
        mIsDone = true;
        mHandler.removeCallbacks(mCountdown);
        mCallback.onPasswordCancelled();
    }

    private void onSubmit() {
        if (mIsChecking || mIsDone || isLockedOut() || mService == null) {
            return;
        }
        final byte[] password = takePassword(mField.getText());
        if (password.length == 0) {
            return;
        }
        setChecking(true);
        BackgroundThread.getExecutor().execute(() -> {
            long result;
            try {
                result = mService.checkPassword(mUserId, password);
            } catch (RemoteException e) {
                Slog.w(TAG, "Could not check the App Lock password", e);
                result = IAppLockCredentialService.RESULT_WRONG;
            } finally {
                Arrays.fill(password, (byte) 0);
            }
            final long checked = result;
            mHandler.post(() -> onChecked(checked));
        });
    }

    private void onChecked(long result) {
        setChecking(false);
        if (mIsDone) {
            return;
        }
        if (result == IAppLockCredentialService.RESULT_OK) {
            dismiss();
            mCallback.onPasswordAccepted();
            return;
        }
        if (result > 0) {
            startLockout(result);
            return;
        }
        mStatus.setText(R.string.app_lock_password_wrong);
    }

    private long getLockoutRemainingMs() {
        if (mService == null) {
            return 0;
        }
        try {
            return mService.getLockoutRemainingMs(mUserId);
        } catch (RemoteException e) {
            return 0;
        }
    }

    private boolean isLockedOut() {
        return mLockoutEndUptimeMs > SystemClock.uptimeMillis();
    }

    private void startLockout(long waitMs) {
        if (waitMs <= 0) {
            return;
        }
        mLockoutEndUptimeMs = SystemClock.uptimeMillis() + waitMs;
        updateLockout();
    }

    private void updateLockout() {
        mHandler.removeCallbacks(mCountdown);
        final long remainingMs = mLockoutEndUptimeMs - SystemClock.uptimeMillis();
        if (remainingMs <= 0) {
            mStatus.setText(null);
            setInputEnabled(true);
            return;
        }
        final int seconds = (int) ((remainingMs + 999) / 1000);
        mStatus.setText(mActivity.getResources().getQuantityString(
                R.plurals.app_lock_password_wait, seconds, seconds));
        setInputEnabled(false);
        mHandler.postDelayed(mCountdown, Math.min(remainingMs, 1000));
    }

    private void setChecking(boolean isChecking) {
        mIsChecking = isChecking;
        setInputEnabled(!isChecking && !isLockedOut());
    }

    private void setInputEnabled(boolean isEnabled) {
        mField.setEnabled(isEnabled);
        final Button positive = mDialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (positive != null) {
            positive.setEnabled(isEnabled);
        }
        if (isEnabled) {
            mField.requestFocus();
        }
    }

    /** The typed password as UTF-8 bytes; the field is emptied. */
    @NonNull
    private static byte[] takePassword(@NonNull Editable text) {
        final char[] chars = new char[text.length()];
        text.getChars(0, chars.length, chars, 0);
        text.clear();
        final ByteBuffer buffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
        final byte[] bytes = Arrays.copyOfRange(buffer.array(), buffer.position(), buffer.limit());
        Arrays.fill(chars, '\0');
        Arrays.fill(buffer.array(), (byte) 0);
        return bytes;
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                mActivity.getResources().getDisplayMetrics());
    }
}
