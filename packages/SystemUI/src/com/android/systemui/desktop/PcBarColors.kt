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

package com.android.systemui.desktop

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Colors of what sits on a PC's bars, the same as the launcher's taskbar (Launcher3's
 * pc_bar_colors.xml), so the status contents match the taskbar's buttons. The bars themselves are
 * not drawn in [surface]: the taskbar takes its own color, from the wallpaper, and the top bar has
 * no background (#248). With Transparency and blur on ([PcBarSettings.glass]) the bars and the shade
 * panels are frosted instead ([pcGlass]): only the screen behind them is blurred.
 */
data class PcBarColors(
    val surface: Color,
    val line: Color,
    val chip: Color,
    val chipHover: Color,
    val text: Color,
    val muted: Color,
    val badge: Color,
    val badgeText: Color,
) {
    companion object {
        private val Light =
            PcBarColors(
                surface = Color(0xFFFBFAFD),
                line = Color(0xFFE3E0EA),
                chip = Color(0xFFEEEBF4),
                chipHover = Color(0xFFE5E1EE),
                text = Color(0xFF1C1A22),
                muted = Color(0xFF625E6C),
                badge = Color(0xFFF59E42),
                badgeText = Color(0xFF1C1A22),
            )

        private val Dark =
            PcBarColors(
                surface = Color(0xFF1C1A23),
                line = Color(0xFF2D2A36),
                chip = Color(0xFF2A2733),
                chipHover = Color(0xFF34303F),
                text = Color(0xFFF2F0F7),
                muted = Color(0xFFAAA5B6),
                badge = Color(0xFFF59E42),
                badgeText = Color(0xFF1C1A22),
            )

        /** The colors of the system's theme. */
        fun of(isDarkTheme: Boolean): PcBarColors = if (isDarkTheme) Dark else Light
    }

    /**
     * On a frosted bar ([pcGlass]) the lines and pills are the text color, see through, so the
     * bar's tone shows in them: the same as Launcher3's PcBar (GLASS_*_ALPHA).
     */
    fun asGlass(): PcBarColors =
        copy(
            line = text.copy(alpha = 0x29 / 255f),
            chip = text.copy(alpha = 0x14 / 255f),
            chipHover = text.copy(alpha = 0x24 / 255f),
        )
}

/**
 * How see through a PC's frosted surface is, light and dark (#248): the bars thinner, the larger
 * panels (quick settings, notifications) a little denser so their text stays readable. Launcher3's
 * PcBar uses the same values for the taskbar (BAR) and the app library (PANEL): change both
 * together.
 */
enum class PcGlassSurface(val alphaLight: Float, val alphaDark: Float) {
    BAR(alphaLight = 0.60f, alphaDark = 0.55f),
    PANEL(alphaLight = 0.70f, alphaDark = 0.65f),
}

/**
 * A PC's frosted [surface] (#248): the palette's secondary tone, translucent, over the screen
 * behind. Light and dark like the theme. Launcher3's taskbar and app library use the same tones
 * (PcBar.glassColor): change both together.
 */
fun pcGlassColor(
    context: Context,
    isDarkTheme: Boolean,
    surface: PcGlassSurface = PcGlassSurface.BAR,
): Color {
    val tone =
        if (isDarkTheme) android.R.color.system_accent2_900 else android.R.color.system_accent2_50
    val alpha = if (isDarkTheme) surface.alphaDark else surface.alphaLight
    return Color(context.getColor(tone)).copy(alpha = alpha)
}

/** Blur radius behind a PC's frosted surfaces, the taskbar's and the app library's too. */
val PcGlassBlurRadius = 48.dp

/**
 * [PcBarSettings.glass] as a state: whether a PC's bars and panels are frosted now. It starts from
 * the setting read at once, so a popup opens frosted instead of flashing opaque for a frame.
 */
@Composable
fun rememberPcGlass(): State<Boolean> {
    val context = LocalContext.current
    val glass = remember(context) { PcBarSettings.glass(context) }
    val initial = remember(context) { PcBarSettings.isGlass(context) }
    return glass.collectAsState(initial = initial)
}

/**
 * How strong the blur of the [pcGlass] surfaces inside is now, 0 to 1, read while they draw. A
 * blur region of the window is not faded by the alpha of the views or layers over it, so a popup
 * that fades in and out ties its blur to its own fade here; without that the blur stays at full
 * strength while the popup fades out and goes only when it has closed (#370).
 */
val LocalPcGlassAlpha = staticCompositionLocalOf<() -> Float> { { 1f } }

/**
 * How many pixels at the top of the [pcGlass] surfaces inside are hidden now, read while they draw.
 * A blur region of the window is not cut by the clip of the views or layers over it, so a popup
 * that comes out from under a bar (and hides its top behind it) cuts its blur here too.
 */
val LocalPcGlassClipTop = staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * Draws [color] behind the element in a rounded rectangle of [cornerRadius], with the screen behind
 * that rectangle blurred: a background blur region of the window (BackgroundBlurDrawable), so
 * nothing else on the screen is blurred and nothing in the window gets slower to touch. The blur
 * fades with [LocalPcGlassAlpha].
 */
@Composable
fun Modifier.pcGlass(color: Color, cornerRadius: Dp): Modifier {
    val view = LocalView.current
    val blur = remember(view) { GlassBlur(view) }
    DisposableEffect(blur) { onDispose { blur.release() } }
    val blurPx = with(LocalDensity.current) { PcGlassBlurRadius.roundToPx() }
    val alpha = LocalPcGlassAlpha.current
    val clipTop = LocalPcGlassClipTop.current
    return drawBehind {
        val radius = min(cornerRadius.toPx(), size.minDimension / 2f)
        blur.draw(
            drawContext.canvas.nativeCanvas,
            size.width.roundToInt(),
            size.height.roundToInt(),
            radius,
            blurPx,
            alpha().coerceIn(0f, 1f),
            clipTop(),
        )
        drawRoundRect(color = color, cornerRadius = CornerRadius(radius))
    }
}

/**
 * The blur region of one frosted element. It is made as soon as its window has a view root, before
 * the element's first frame: a blur region reaches the screen only from the frame after the one
 * that made it, so one made while drawing left a popup's first frame unblurred (a flat flash).
 */
private class GlassBlur(private val view: View) {
    private var drawable: BackgroundBlurDrawable? = view.viewRootImpl?.createBackgroundBlurDrawable()

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        cornerRadius: Float,
        blurPx: Int,
        alpha: Float,
        clipTop: Float,
    ) {
        val blur =
            drawable ?: view.viewRootImpl?.createBackgroundBlurDrawable()?.also { drawable = it }
        blur ?: return
        blur.setVisible(true, false)
        blur.setBlurRadius(blurPx)
        // Under a hidden top the blur starts square at the line that hides it.
        val top = clipTop.coerceIn(0f, height.toFloat()).roundToInt()
        if (top > 0) {
            blur.setCornerRadius(0f, 0f, cornerRadius, cornerRadius)
        } else {
            blur.setCornerRadius(cornerRadius)
        }
        // Before the bounds: the drawable makes its shape there, and none while its alpha is 0.
        blur.setAlpha((alpha * 255).roundToInt())
        blur.setBounds(0, top, width, height)
        blur.draw(canvas)
    }

    fun release() {
        drawable?.setVisible(false, false)
        drawable = null
    }
}
