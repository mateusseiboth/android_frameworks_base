/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.scene.shared.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * Delegates calls to a runtime-provided [SceneDataSource] or to a no-op implementation if a
 * delegate isn't set.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SceneDataSourceDelegator(applicationScope: CoroutineScope, config: SceneContainerConfig) :
    SceneDataSource {
    private val noOpDelegate = NoOpSceneDataSource(config.initialSceneKey)
    private val delegateMutable = MutableStateFlow<SceneDataSource>(noOpDelegate)
    private var delegateState by mutableStateOf<SceneDataSource>(noOpDelegate)

    override val currentScene: StateFlow<SceneKey> =
        delegateMutable
            .flatMapLatest { delegate -> delegate.currentScene }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = config.initialSceneKey,
            )

    override val transitionState: TransitionState
        get() = delegateState.transitionState

    override val currentOverlays: StateFlow<Set<OverlayKey>> =
        delegateMutable
            .flatMapLatest { delegate -> delegate.currentOverlays }
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = emptySet(),
            )

    /**
     * The scene asked for while no delegate is set, before the scene container is composed. The
     * container starts on it instead of the initial scene. Without it the change was lost: an
     * unlock right at SystemUI's start (a PC's bar layout restart keeps the session unlocked) went
     * to Gone, and the lock screen came back with "Click to unlock". The container reads it before
     * its first composition and does not snap to it later, because a snap made while the
     * composition applies its effects is not recomposed: the shade window then stayed visible and
     * took every click (#453).
     */
    var pendingScene: SceneKey? = null
        private set

    override fun changeScene(toScene: SceneKey, transitionKey: TransitionKey?) {
        if (delegateState === noOpDelegate) pendingScene = toScene
        delegateState.changeScene(toScene = toScene, transitionKey = transitionKey)
    }

    override fun showOverlay(overlay: OverlayKey, transitionKey: TransitionKey?) {
        delegateState.showOverlay(overlay = overlay, transitionKey = transitionKey)
    }

    override fun hideOverlay(overlay: OverlayKey, transitionKey: TransitionKey?) {
        delegateState.hideOverlay(overlay = overlay, transitionKey = transitionKey)
    }

    override fun replaceOverlay(from: OverlayKey, to: OverlayKey, transitionKey: TransitionKey?) {
        delegateState.replaceOverlay(from = from, to = to, transitionKey = transitionKey)
    }

    override fun freezeAndAnimateToCurrentState() {
        delegateState.freezeAndAnimateToCurrentState()
    }

    override fun instantlyTransitionTo(scene: SceneKey?, overlays: Set<OverlayKey>?) {
        if (delegateState === noOpDelegate && scene != null) pendingScene = scene
        delegateState.instantlyTransitionTo(scene = scene, overlays = overlays)
    }

    override fun startTransitionImmediately(transition: TransitionState.Transition) {
        delegateState.startTransitionImmediately(transition)
    }

    /**
     * Binds the current, dependency injection provided [SceneDataSource] to the given object.
     *
     * In other words: once this is invoked, the state and functionality of the [SceneDataSource]
     * will be served by the given [delegate].
     *
     * If `null` is passed in, the delegator will use a no-op implementation of [SceneDataSource].
     *
     * This removes any previously set delegate. The given [delegate] is expected to start on
     * [pendingScene], which is cleared.
     */
    fun setDelegate(delegate: SceneDataSource?) {
        val newDelegate = delegate ?: noOpDelegate
        this.delegateState = newDelegate
        delegateMutable.value = newDelegate
        if (delegate != null) pendingScene = null
    }
}
