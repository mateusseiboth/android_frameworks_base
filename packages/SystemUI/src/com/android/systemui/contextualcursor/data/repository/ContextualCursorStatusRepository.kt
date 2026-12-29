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

package com.android.systemui.contextualcursor.data.repository

import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * PC: the last status Google's Magic Pointer reported through ContextualCursorService, per user
 * (one Magic Pointer runs in each user that has it). Values are IAppStatus constants.
 */
@SysUISingleton
class ContextualCursorStatusRepository @Inject constructor() {
    private val _statuses = MutableStateFlow<Map<Int, Int>>(emptyMap())

    /** User id to the IAppStatus value its Magic Pointer reported last. */
    val statuses: StateFlow<Map<Int, Int>> = _statuses.asStateFlow()

    /** Called from binder threads. */
    fun update(userId: Int, status: Int) {
        _statuses.update { it + (userId to status) }
    }

    /** Every Magic Pointer left the service: nothing they reported is current any more. */
    fun clear() {
        _statuses.value = emptyMap()
    }
}
