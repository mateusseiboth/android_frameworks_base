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

package com.android.systemui.desktop.tray.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput

private class PointerActions(
    val onSecondaryClick: () -> Unit,
    val onMiddleClick: () -> Unit,
    val onScroll: (Float, Float) -> Unit,
)

/**
 * The right and middle buttons and the wheel over a tray icon. They are taken before the modifiers
 * that follow see them; everything else (the left button, touch) goes on to those.
 */
@Composable
internal fun Modifier.linuxTrayPointer(
    onSecondaryClick: () -> Unit,
    onMiddleClick: () -> Unit,
    onScroll: (x: Float, y: Float) -> Unit,
): Modifier {
    val actions by rememberUpdatedState(PointerActions(onSecondaryClick, onMiddleClick, onScroll))
    return pointerInput(Unit) {
        awaitPointerEventScope {
            var pressed: ((PointerActions) -> Unit)? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Scroll -> {
                        val delta = event.scrollDelta()
                        actions.onScroll(delta.x, delta.y)
                        event.consume()
                    }
                    PointerEventType.Press -> {
                        pressed = findButtonAction(event.buttons)
                        if (pressed != null) event.consume()
                    }
                    PointerEventType.Release -> {
                        pressed?.let { action ->
                            event.consume()
                            action(actions)
                        }
                        pressed = null
                    }
                    else -> if (pressed != null) event.consume()
                }
            }
        }
    }
}

private val BUTTON_ACTIONS: List<Pair<(PointerButtons) -> Boolean, (PointerActions) -> Unit>> =
    listOf(
        Pair({ it.isSecondaryPressed }, { it.onSecondaryClick() }),
        Pair({ it.isTertiaryPressed }, { it.onMiddleClick() }),
    )

private fun findButtonAction(buttons: PointerButtons): ((PointerActions) -> Unit)? =
    BUTTON_ACTIONS.firstOrNull { (isPressed, _) -> isPressed(buttons) }?.second

private fun PointerEvent.scrollDelta(): Offset =
    changes.fold(Offset.Zero) { total, change -> total + change.scrollDelta }

private fun PointerEvent.consume() = changes.forEach { it.consume() }
