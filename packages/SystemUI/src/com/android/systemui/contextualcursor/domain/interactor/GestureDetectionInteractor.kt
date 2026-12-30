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

import android.os.SystemProperties
import android.util.Log
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.interactor.MultiDisplayCursorPositionInteractor
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.domain.interactor.DisplayWindowPropertiesInteractor
import com.android.systemui.util.time.SystemClock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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

    /** PC: moves before this time do not count (the cooldown after a shake, see isCursorShaking). */
    @Volatile private var quietUntil = 0L

    /** PC: the last line logged with persist.sys.pc.shake.debug, so a still pointer logs once. */
    private var lastDebugLine = ""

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
                            quietUntil = currentTime + COOLDOWN_MS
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

    // PC: a shake is many big, fast strokes back and forth, which a pointer that aims, corrects or
    // closes a window never makes (#723, #606: Magic Pointer opened every 3 s on ordinary moves).
    // Strokes along x under JITTER_PX are skipped and same-way moves add up into one stroke; a
    // stroke counts when it is at least the sensitivity's length and speed, and the back and forth
    // ones in a row must be of a similar size. After a shake, the moves until the cooldown ends do
    // not count, so closing what the shake opened cannot open it again.
    private fun isCursorShaking(positions: List<TimedPosition>): Boolean {
        val recent = positions.filter { it.timestamp >= quietUntil }
        if (recent.size < 2) return false

        val minX = recent.minOf { it.pos.x }
        val maxX = recent.maxOf { it.pos.x }
        val minY = recent.minOf { it.pos.y }
        val maxY = recent.maxOf { it.pos.y }

        val windowProperties =
            displayWindowPropertiesInteractor.getForBaseApplication(recent.last().pos.displayId)
                ?: return false
        val windowDensity = windowProperties.windowManager.currentWindowMetrics.density

        val limits = thresholds
        // Never smaller in pixels than in dp: a low density screen must not shrink the shake.
        val scale = max(windowDensity, 1f)
        val rangeThresholdPx = limits.rangeDp * scale
        val inRange = (maxX - minX) < rangeThresholdPx && (maxY - minY) < rangeThresholdPx
        val allStrokes = strokesOf(recent)
        val strokes = allStrokes
            .filter { it.length >= limits.minStrokeDp * scale }
            .filter { it.length / it.durationMs >= limits.minSpeedDpPerMs * scale }
        val changes = longestBackAndForth(strokes, limits.maxStrokeRatio) - 1
        val shaking = inRange && changes >= limits.directionChanges
        if (allStrokes.size >= 2) logEvaluation(allStrokes, strokes.size, changes, inRange, shaking, scale)
        return shaking
    }

    /**
     * PC: with persist.sys.pc.shake.debug=1, one line per evaluation that has strokes: every stroke
     * along x (dp and dp/ms), how many passed the length and speed, the back and forth changes, and
     * whether the area was small enough. The next log then shows why a shake did not open (#720).
     */
    private fun logEvaluation(
        all: List<Stroke>,
        passed: Int,
        changes: Int,
        inRange: Boolean,
        shaking: Boolean,
        scale: Float,
    ) {
        if (!SystemProperties.getBoolean(DEBUG_PROP, false)) return
        val line =
            "shake=$shaking changes=$changes/${thresholds.directionChanges} inRange=$inRange " +
                "passed=$passed/${all.size} strokes=" +
                all.joinToString(" ") {
                    "%.0fdp@%.2f".format(it.length / scale, it.length / scale / it.durationMs)
                }
        if (line == lastDebugLine) return
        lastDebugLine = line
        Log.d(TAG, line)
    }

    /** One way of a shake along x: its direction, length in px and duration. */
    private data class Stroke(val sign: Float, val length: Float, val durationMs: Float)

    /**
     * The strokes along x, moves the same way added up. A move is measured from the last point
     * that counted, so many small moves of a touchpad (a few px each at its event rate) add up
     * into a stroke instead of each being skipped as wobble under [JITTER_PX].
     */
    private fun strokesOf(positions: List<TimedPosition>): List<Stroke> {
        val strokes = mutableListOf<Stroke>()
        var runSign = 0f
        var length = 0f
        var start = 0L
        var end = 0L
        var anchor = positions.firstOrNull() ?: return strokes
        positions.drop(1).forEach { next ->
            val current = anchor
            val deltaX = next.pos.x - current.pos.x
            if (abs(deltaX) < JITTER_PX) return@forEach
            anchor = next
            val deltaSign = sign(deltaX)
            if (deltaSign != runSign && length > 0f) {
                strokes += Stroke(runSign, length, max(end - start, 1L).toFloat())
                length = 0f
            }
            if (deltaSign != runSign || length == 0f) start = current.timestamp
            runSign = deltaSign
            length += abs(deltaX)
            end = next.timestamp
        }
        if (length > 0f) strokes += Stroke(runSign, length, max(end - start, 1L).toFloat())
        return strokes
    }

    /** The most strokes in a row that each go the other way and are of a similar size. */
    private fun longestBackAndForth(strokes: List<Stroke>, maxStrokeRatio: Float): Int {
        var longest = 0
        var current = 0
        var previous: Stroke? = null
        strokes.forEach { stroke ->
            val last = previous
            val continues =
                last != null &&
                    stroke.sign != last.sign &&
                    max(stroke.length, last.length) <= maxStrokeRatio * min(stroke.length, last.length)
            current = if (continues) current + 1 else 1
            longest = max(longest, current)
            previous = stroke
        }
        return longest
    }

    private data class TimedPosition(val pos: CursorPosition, val timestamp: Long)

    /** How fast, how wide, how many and how long the back and forth moves of a shake are. */
    private data class ShakeThresholds(
        val durationMs: Long,
        val rangeDp: Float,
        val directionChanges: Int,
        val minStrokeDp: Float,
        val minSpeedDpPerMs: Float,
        val maxStrokeRatio: Float = 3f,
    )

    private data class CooldownState(val lastShakeTime: Long, val isShaking: Boolean)

    companion object {
        /**
         * PC: low, medium and high sensitivity. A shake is several big strokes inside a wide area,
         * as the owner asked: medium 6 strokes (5 direction changes) of 80 dp within 1.2 s, low 8
         * strokes of 120 dp. AOSP's 3 changes inside 100 dp opened on aiming corrections. High,
         * which the person picks, is made for a touchpad, where it still did not open (#720): 3
         * strokes of 30 dp at 120 dp/s within 1.5 s, inside 800 dp (pointer acceleration makes a
         * quick touchpad shake wide) and with strokes up to 4 times the one before.
         */
        private val SENSITIVITIES =
            listOf(
                ShakeThresholds(1400L, 400f, directionChanges = 7, minStrokeDp = 120f, minSpeedDpPerMs = 0.35f),
                ShakeThresholds(1200L, 400f, directionChanges = 5, minStrokeDp = 80f, minSpeedDpPerMs = 0.3f),
                ShakeThresholds(
                    1500L,
                    800f,
                    directionChanges = 2,
                    minStrokeDp = 30f,
                    minSpeedDpPerMs = 0.12f,
                    maxStrokeRatio = 4f,
                ),
            )
        private const val DEFAULT_SENSITIVITY = 1

        private const val COOLDOWN_MS = 3000L

        /** PC: logs every shake evaluation (see logEvaluation). */
        private const val DEBUG_PROP = "persist.sys.pc.shake.debug"

        /** PC: moves this small (in px) are a touchpad's or a sensor's wobble, not a stroke. */
        private const val JITTER_PX = 2f

        private const val TAG = "GestureDetectInteractor"
    }
}
