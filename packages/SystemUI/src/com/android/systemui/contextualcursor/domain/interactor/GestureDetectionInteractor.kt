/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.contextualcursor.domain.interactor

import android.util.Log
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.interactor.MultiDisplayCursorPositionInteractor
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.domain.interactor.DisplayWindowPropertiesInteractor
import com.android.systemui.util.time.SystemClock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch

class GestureDetectionInteractor
@Inject
constructor(
    private val cursorInteractor: MultiDisplayCursorPositionInteractor,
    private val displayWindowPropertiesInteractor: DisplayWindowPropertiesInteractor,
    private val systemClock: SystemClock,
    @param:Background private val backgroundScope: CoroutineScope,
) {
    interface OnShakeGestureListener {
        /** Notifies that a shake gesture has been detected. */
        fun onShakeGestureDetected()
    }

    private val listeners = ConcurrentHashMap.newKeySet<OnShakeGestureListener>()
    private var detectionJob: Job? = null

    /** PC: the person's shake sensitivity (pc_smart_pointer_shake_sensitivity), see [SENSITIVITIES]. */
    @Volatile private var thresholds = SENSITIVITIES[DEFAULT_SENSITIVITY]

    /** PC: sets the shake sensitivity, an index in [SENSITIVITIES]; unknown values are medium. */
    fun setSensitivity(index: Int) {
        thresholds = SENSITIVITIES.getOrElse(index) { SENSITIVITIES[DEFAULT_SENSITIVITY] }
    }

    fun addShakeGestureListener(listener: OnShakeGestureListener) {
        val wasEmpty = listeners.isEmpty()
        listeners.add(listener)
        if (wasEmpty) {
            startDetection()
        }
    }

    fun removeShakeGestureListener(listener: OnShakeGestureListener) {
        listeners.remove(listener)
        if (listeners.isEmpty()) stopDetection()
    }

    // PC: no flag check; ContextualCursorInteractor adds a listener only while the person has the
    // pointer actions and their shake switched on.
    private fun startDetection() {
        if (detectionJob != null) {
            Log.w(TAG, "startDetection is called when the detection is running.")
            return
        }

        detectionJob =
            backgroundScope.launch {
                cursorInteractor.cursorPositions
                    .filterNotNull()
                    .map { pos: CursorPosition ->
                        TimedPosition(pos, systemClock.currentTimeMillis())
                    }
                    .scan(emptyList<TimedPosition>()) { recentPositions, newTimedPosition ->
                        val currentTime = newTimedPosition.timestamp
                        (recentPositions.filter {
                            currentTime - it.timestamp <= thresholds.durationMs
                        } + newTimedPosition)
                    }
                    .map(::isCursorShaking)
                    .distinctUntilChanged()
                    .scan(CooldownState(0L, false)) { state, startToShake ->
                        val currentTime = systemClock.currentTimeMillis()
                        if (startToShake && currentTime - state.lastShakeTime >= COOLDOWN_MS) {
                            CooldownState(currentTime, true)
                        } else {
                            CooldownState(state.lastShakeTime, false)
                        }
                    }
                    .filter { it.isShaking }
                    .collect { notifyListeners() }
            }
    }

    private fun stopDetection() {
        detectionJob?.cancel()
        detectionJob = null
    }

    private fun notifyListeners() {
        listeners.forEach { it.onShakeGestureDetected() }
    }

    // TODO: b/484184229 - This is an early version of mouse shaking detection algorithm and is
    //  expected to evolve.
    private fun isCursorShaking(positions: List<TimedPosition>): Boolean {
        if (positions.isEmpty()) return false

        val minX = positions.minOf { it.pos.x }
        val maxX = positions.maxOf { it.pos.x }
        val minY = positions.minOf { it.pos.y }
        val maxY = positions.maxOf { it.pos.y }

        val windowProperties =
            displayWindowPropertiesInteractor.getForBaseApplication(positions.last().pos.displayId)
                ?: return false
        val windowDensity = windowProperties.windowManager.currentWindowMetrics.density

        val limits = thresholds
        val rangeThresholdPx = limits.rangeDp * windowDensity
        val inRange = (maxX - minX) < rangeThresholdPx && (maxY - minY) < rangeThresholdPx
        if (!inRange) return false

        val directionChanges = countStrokes(positions, MIN_STROKE_DP * windowDensity) - 1
        return directionChanges >= limits.directionChanges
    }

    /**
     * PC: the back and forth strokes along x. Moves under [JITTER_PX] are skipped and moves the same
     * way add up, and a stroke counts once it covered [minStrokePx] the other way from the last one.
     * Counting every sign flip of the raw deltas took a touchpad's 1 px wobble during a slow, precise
     * move for a shake and opened the pointer actions (#723).
     */
    private fun countStrokes(positions: List<TimedPosition>, minStrokePx: Float): Int {
        var strokes = 0
        var countedSign = 0f
        var runSign = 0f
        var runLength = 0f
        positions
            .zipWithNext { current, next -> next.pos.x - current.pos.x }
            .filter { deltaX -> abs(deltaX) >= JITTER_PX }
            .forEach { deltaX ->
                val deltaSign = sign(deltaX)
                if (deltaSign != runSign) runLength = 0f
                runSign = deltaSign
                runLength += abs(deltaX)
                if (runLength < minStrokePx || runSign == countedSign) return@forEach
                strokes++
                countedSign = runSign
            }
        return strokes
    }

    private data class TimedPosition(val pos: CursorPosition, val timestamp: Long)

    /** How fast, how tight and how many back and forth moves make a shake. */
    private data class ShakeThresholds(
        val durationMs: Long,
        val rangeDp: Float,
        val directionChanges: Int,
    )

    private data class CooldownState(val lastShakeTime: Long, val isShaking: Boolean)

    companion object {
        /**
         * PC: low, medium and high sensitivity. Medium is AOSP's values (3 direction changes within
         * 500 ms inside 100 dp); low asks for one more change in less time, high allows a slower and
         * wider shake.
         */
        private val SENSITIVITIES =
            listOf(
                ShakeThresholds(durationMs = 400L, rangeDp = 80f, directionChanges = 4),
                ShakeThresholds(durationMs = 500L, rangeDp = 100f, directionChanges = 3),
                ShakeThresholds(durationMs = 700L, rangeDp = 160f, directionChanges = 3),
            )
        private const val DEFAULT_SENSITIVITY = 1

        private const val COOLDOWN_MS = 3000L

        /** PC: the shortest move that counts as a stroke of a shake, in dp (#723). */
        private const val MIN_STROKE_DP = 12f

        /** PC: moves this small (in px) are a touchpad's or a sensor's wobble, not a stroke. */
        private const val JITTER_PX = 2f

        private const val TAG = "GestureDetectInteractor"
    }
}
