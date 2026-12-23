/*
 * Copyright (C) 2026 The LineageOS for PCs Project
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

package com.android.internal.os;

import android.app.Service;
import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.util.ArrayMap;

import dalvik.system.BaseDexClassLoader;

/**
 * Runs a service declared with {@code android:nativeService} inside a regular app process.
 *
 * <p>The native app zygote ({@code zygote_next}) loads the service library with the host linker
 * only. An app whose code the CPU runs through the native bridge, such as an ARM only Chromium
 * build on x86, cannot start its native services there (#505), and Chromium has no fallback when
 * one does not start, so no renderer ever came up. ActivityManager starts such a service in a
 * managed process instead and this class stands in for it: the library is loaded through the
 * app's class loader namespace, which goes through the native bridge, and the ANativeService entry
 * point and callbacks are called the way native_activity_thread calls them.
 *
 * @hide
 */
public final class NativeServiceHost extends Service {
    /** {@link ServiceInfo#metaData} key with the service library, filled by ActivityManager. */
    public static final String META_LIBRARY_NAME =
            "com.android.internal.os.NativeServiceHost.LIBRARY_NAME";
    /** {@link ServiceInfo#metaData} key with the entry point, filled by ActivityManager. */
    public static final String META_FUNCTION_NAME =
            "com.android.internal.os.NativeServiceHost.FUNCTION_NAME";

    // Same defaults as the native path (NativeApplicationThreadWrapper).
    private static final String DEFAULT_LIBRARY_NAME = "libmain.so";
    private static final String DEFAULT_FUNCTION_NAME = "ANativeService_onCreate";

    private final String mLibraryName;
    private final String mFunctionName;
    // ActivityManager keeps one binding per filter-equal Intent (IntentBindRecord); the native
    // callbacks identify it by a token, like the bind tokens of native_activity_thread.
    private final ArrayMap<Intent.FilterComparison, Long> mBindTokens = new ArrayMap<>();
    private long mNextBindToken = 1;
    private long mNativeService;

    /** True for a service that has to be run by this class in a managed process. */
    public static boolean isNativeService(ServiceInfo info) {
        return (info.flags & ServiceInfo.FLAG_NATIVE_SERVICE) != 0;
    }

    public NativeServiceHost(ServiceInfo info) {
        final Bundle meta = info.metaData != null ? info.metaData : Bundle.EMPTY;
        mLibraryName = meta.getString(META_LIBRARY_NAME, DEFAULT_LIBRARY_NAME);
        mFunctionName = meta.getString(META_FUNCTION_NAME, DEFAULT_FUNCTION_NAME);
    }

    @Override
    public void onCreate() {
        final ClassLoader classLoader = getClassLoader();
        final String libraryPath = classLoader instanceof BaseDexClassLoader
                ? ((BaseDexClassLoader) classLoader).getLdLibraryPath() : null;
        mNativeService = nativeCreate(classLoader, libraryPath,
                getApplicationInfo().targetSdkVersion, mLibraryName, mFunctionName);
        if (mNativeService == 0) {
            throw new IllegalStateException("Cannot start the native service " + mFunctionName
                    + " of " + mLibraryName);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return nativeBind(mNativeService, getBindToken(intent), intent.getAction(),
                intent.getDataString());
    }

    @Override
    public boolean onUnbind(Intent intent) {
        return nativeUnbind(mNativeService, getBindToken(intent));
    }

    @Override
    public void onRebind(Intent intent) {
        nativeRebind(mNativeService, getBindToken(intent));
    }

    @Override
    public void onTrimMemory(int level) {
        // ANativeServiceTrimMemoryLevel has only these two, with the same values.
        if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
                || level == ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            nativeTrimMemory(mNativeService, level);
        }
    }

    @Override
    public void onDestroy() {
        nativeDestroy(mNativeService);
        mNativeService = 0;
    }

    private long getBindToken(Intent intent) {
        final Intent.FilterComparison key = new Intent.FilterComparison(intent);
        final Long token = mBindTokens.get(key);
        if (token != null) {
            return token;
        }
        final long newToken = mNextBindToken++;
        mBindTokens.put(key, newToken);
        return newToken;
    }

    private static native long nativeCreate(ClassLoader classLoader, String libraryPath,
            int targetSdkVersion, String libraryName, String functionName);
    private static native IBinder nativeBind(long service, long bindToken, String action,
            String data);
    private static native boolean nativeUnbind(long service, long bindToken);
    private static native void nativeRebind(long service, long bindToken);
    private static native void nativeTrimMemory(long service, int level);
    private static native void nativeDestroy(long service);
}
