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

import android.annotation.UserIdInt;

/**
 * What the rest of system_server needs from {@link AppLockCredentialService}. The service's lock is
 * a leaf: nothing else is called while it is held.
 */
public interface AppLockCredentialInternal {

    /**
     * Whether the user has set an App Lock password. The first call for a user that has not started
     * reads its file.
     */
    boolean hasPassword(@UserIdInt int userId);

    /**
     * How long an app stays unlocked after it leaves the screen, in milliseconds, or
     * {@link com.android.internal.app.IAppLockCredentialService#RELOCK_ON_SCREEN_OFF_ONLY}. Never
     * touches the disk (the default delay until the user has started), so it is safe to call while
     * holding the ActivityManagerService lock.
     */
    long getRelockDelayMs(@UserIdInt int userId);
}
