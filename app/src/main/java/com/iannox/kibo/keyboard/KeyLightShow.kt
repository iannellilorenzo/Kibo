package com.iannox.kibo.keyboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import com.iannox.kibo.themes.ThemeLooks
import com.iannox.kibo.ui.withAlpha
import kotlin.math.abs
import kotlin.math.hypot

/** Draws the [KeyLight] of the last keys pressed over the ones in [grid]. Allocates nothing: it follows every press and every move of a glide. */
internal class KeyLightShow(private val view: View, private val grid: KeyGrid) {
    var light = KeyLight()

    /** What [ThemeLooks.THEME_COLOR] stands for. */
    var themeColor = 0
    var followGlides = true

    private class Press {
        var x = 0f
        var y = 0f
        var at = 0L
        var hue = 0f
        var style = KeyLights.OFF
    }

    // As many keys as a fast glide leaves behind before the first is out.
    private val presses = Array(16) { Press() }
    private var last = 0
    private var lastKey = -1
    private val hsv = floatArrayOf(0f, 0.85f, 1f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun press(key: Int) = start(key, light.style, HUE_STEP)

    /** Only a glow: a wave from every key on the way would light them all. */
    fun glideOver(x: Float, y: Float) {
        if (light.style == KeyLights.OFF || !followGlides) return
        val key = grid.keyAt(x, y)
        if (key != -1 && key != lastKey) start(key, KeyLights.GLOW, GLIDE_HUE_STEP)
    }

    private fun start(key: Int, style: Int, hueStep: Float) {
        if (light.style == KeyLights.OFF) return
        lastKey = key
        val bounds = grid.boundsOf(key)
        val hue = presses[last].hue + hueStep
        last = (last + 1) % presses.size
        presses[last].apply {
            x = bounds.exactCenterX()
            y = bounds.exactCenterY()
            at = SystemClock.uptimeMillis()
            this.hue = hue % 360f
            this.style = style
        }
        view.postInvalidateOnAnimation()
    }

    fun draw(canvas: Canvas, cornerPx: Float) {
        if (light.style == KeyLights.OFF) return
        val now = view.drawingTime
        if (presses.none { now - it.at < durationMs(it.style) }) return
        val reach = view.width * light.reach / 100f
        grid.forEach { key, _ ->
            val bounds = grid.boundsOf(key)
            var brightest = 0f
            var color = 0
            for (press in presses) {
                // Pressed after this frame began, it is a little in the future.
                val age = ((now - press.at) / durationMs(press.style)).coerceAtLeast(0f)
                if (age >= 1f) continue
                val dx = bounds.exactCenterX() - press.x
                val dy = bounds.exactCenterY() - press.y
                val level = level(press.style, dx, dy, bounds.width(), bounds.height(), reach, age)
                if (level > brightest) {
                    brightest = level
                    color = colorOf(press, hypot(dx, dy) / reach)
                }
            }
            if (brightest > 0f) {
                paint.color = withAlpha(color, (brightest * light.strength / 100f * MAX_ALPHA).toInt())
                bounds.run { canvas.drawRoundRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), cornerPx, cornerPx, paint) }
            }
        }
        view.postInvalidateOnAnimation()
    }

    private fun durationMs(style: Int) = (if (style == KeyLights.WAVE) 750f else 500f) * 100 / light.speed

    private fun colorOf(press: Press, distance: Float): Int = when (light.color) {
        ThemeLooks.THEME_COLOR -> themeColor
        ThemeLooks.RAINBOW -> {
            hsv[0] = (press.hue + distance * HUE_SPREAD) % 360f
            Color.HSVToColor(hsv)
        }
        else -> light.color
    }

    companion object {
        /** Letters still show through. */
        private const val MAX_ALPHA = 200f

        // Keys pressed in a row get colors far from each other.
        private const val HUE_STEP = 137.5f
        /** Along a glide they blend into each other instead. */
        private const val GLIDE_HUE_STEP = 24f
        private const val HUE_SPREAD = 220f

        /**
         * How bright, from 0 to 1, a key is whose centre is [dx] and [dy] away from the one pressed;
         * [age] goes from 0 at the press to 1 when the light is out.
         */
        fun level(style: Int, dx: Float, dy: Float, width: Int, height: Int, reach: Float, age: Float): Float {
            val left = 1 - age
            val sameColumn = abs(dx) * 2 < width
            val sameRow = abs(dy) * 2 < height
            // The space bar is as near as the part of it that is nearest.
            val distance = hypot((abs(dx) - (width - height).coerceAtLeast(0) / 2f).coerceAtLeast(0f), dy)
            return when (style) {
                KeyLights.GLOW -> if (sameColumn && sameRow) left else 0f
                KeyLights.WAVE -> {
                    val front = reach * (1 - left * left)
                    (1 - abs(distance - front) / (height * 1.1f)).coerceAtLeast(0f) * left
                }
                KeyLights.CROSS -> if (sameColumn || sameRow) (1 - distance / reach).coerceAtLeast(0f) * left else 0f
                else -> 0f
            }
        }
    }
}
