package com.iannox.kibo.keyboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.withAlpha
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Draws the [KeyEffect]s that leave the key, over all of them. Allocates nothing: it follows every press. */
internal class KeyEffectShow(private val view: View) {
    var effect = KeyEffect()

    /** What [ThemeLooks.THEME_COLOR] stands for. */
    var themeColor = 0

    private class Press {
        var x = 0f
        var y = 0f
        var at = 0L
        var hue = 0f
        var style = KeyEffects.OFF
    }

    // As many as fast thumbs start before the first is over.
    private val presses = Array(10) { Press() }
    private var last = 0
    private val hsv = floatArrayOf(0f, 0.85f, 1f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun press(x: Float, y: Float) {
        if (effect.style != KeyEffects.RIPPLE && effect.style != KeyEffects.PARTICLES) return
        val hue = (presses[last].hue + HUE_STEP) % 360f
        last = (last + 1) % presses.size
        presses[last].let {
            it.x = x
            it.y = y
            it.at = SystemClock.uptimeMillis()
            it.hue = hue
            it.style = effect.style
        }
        view.postInvalidateOnAnimation()
    }

    fun draw(canvas: Canvas) {
        val now = view.drawingTime
        var drawn = false
        for (press in presses) {
            // Pressed after this frame began, it is a little in the future.
            val age = ((now - press.at) / durationMs(press.style)).coerceAtLeast(0f)
            if (press.style == KeyEffects.OFF || age >= 1f) continue
            drawn = true
            val reach = view.dp(MAX_REACH_DP) * effect.strength / 100f
            if (press.style == KeyEffects.RIPPLE) drawRipple(canvas, press, age, reach) else drawParticles(canvas, press, age, reach)
        }
        if (drawn) view.postInvalidateOnAnimation()
    }

    private fun durationMs(style: Int) = if (style == KeyEffects.RIPPLE) 480f else 650f

    private fun drawRipple(canvas: Canvas, press: Press, age: Float, reach: Float) {
        val left = 1 - age
        val radius = reach * spread(age)
        val color = colorOf(press.hue)
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(color, (left * 70).toInt())
        canvas.drawCircle(press.x, press.y, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = view.dp(5) * left
        paint.color = withAlpha(color, (left * 230).toInt())
        canvas.drawCircle(press.x, press.y, radius, paint)
    }

    private fun drawParticles(canvas: Canvas, press: Press, age: Float, reach: Float) {
        paint.style = Paint.Style.FILL
        for (i in 0 until PARTICLES) {
            val angle = (i + chance(press.at, i)) / PARTICLES * 2 * PI.toFloat()
            val distance = reach * spread(age) * (0.5f + chance(press.at, i + PARTICLES) / 2)
            val radius = view.dp(4) * (0.5f + chance(press.at, i + 2 * PARTICLES) / 2) * (1 - age)
            paint.color = withAlpha(colorOf(press.hue + i * 360f / PARTICLES), ((1 - age * age) * 255).toInt())
            canvas.drawCircle(press.x + cos(angle) * distance, press.y + sin(angle) * distance + reach * FALL * age * age, radius, paint)
        }
    }

    private fun colorOf(hue: Float): Int = when (effect.color) {
        ThemeLooks.THEME_COLOR -> themeColor
        ThemeLooks.RAINBOW -> {
            hsv[0] = hue % 360f
            Color.HSVToColor(hsv)
        }
        else -> effect.color
    }

    companion object {
        /** Out from under the thumb that covers the key. */
        private const val MAX_REACH_DP = 100
        private const val PARTICLES = 14
        private const val FALL = 0.45f

        // Keys pressed in a row get colors far from each other.
        private const val HUE_STEP = 137.5f

        /** Fast at first, as what is thrown. */
        fun spread(age: Float) = 1 - (1 - age) * (1 - age)

        /** From 0 to 1, always the same for a press and a number: what flies is worked out anew at each frame. */
        fun chance(seed: Long, number: Int): Float {
            var bits = seed * 31 + number
            bits = (bits xor (bits ushr 30)) * -0x40a7b892e31b1a47L
            bits = (bits xor (bits ushr 27)) * -0x6b2fb644ecceee15L
            return ((bits xor (bits ushr 31)) ushr 40) / (1L shl 24).toFloat()
        }
    }
}
