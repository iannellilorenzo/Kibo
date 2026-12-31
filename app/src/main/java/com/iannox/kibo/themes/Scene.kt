package com.iannox.kibo.themes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.tone
import com.iannox.kibo.ui.turned
import com.iannox.kibo.ui.withAlpha
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** What Kibo draws behind the keys, small and then enlarged: nothing in it is sharp. Never reordered: a number stands for each. */
internal enum class Scene(val title: Int, val width: Int, val height: Int, val lastsMs: Int) {
    AURORA(R.string.scene_aurora, 180, 150, 40_000),
    WAVES(R.string.scene_waves, 360, 300, 24_000),
    BUBBLES(R.string.scene_bubbles, 360, 300, 40_000);

    val number get() = ordinal + 1

    companion object {
        const val NONE = 0

        /** Null for none, and for one of a newer Kibo. */
        fun of(number: Int) = entries.getOrNull(number - 1)
    }
}

/** A scene that is on, and how much of it there is to see. */
internal data class ScenePick(val scene: Scene, val strengthPct: Int, val keyOpacityPct: Int) {
    companion object {
        /** The [theme]'s own, or else that of all. Null for none. */
        fun of(context: Context, theme: ThemePick): ScenePick? {
            val own = if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(context, theme.own) else null
            if (own != null && own.scene != OwnTheme.SCENE_AS_OTHERS) return own.scenePick
            // It is there to stay black.
            if (theme.mode == ThemeSettings.THEME_AMOLED) return null
            val scene = Scene.of(ThemeSettings.THEME_SCENE.get(context)) ?: return null
            return ScenePick(scene, ThemeSettings.SCENE_STRENGTH_PCT.get(context), ThemeSettings.SCENE_KEY_OPACITY_PCT.get(context))
        }
    }
}

/** A [scene] over a [page], in [colors] that do not get in the way of what is written there. It ends as it starts, to go on for good. */
internal data class DrawnScene(private val scene: Scene, private val page: Int, private val colors: List<Int>) : BackPicture {
    override fun moves(context: Context) = true

    override fun still(context: Context): Bitmap? = orNull {
        Bitmap.createBitmap(scene.width, scene.height, Bitmap.Config.ARGB_8888).also { frames(context).draw(Canvas(it), 0) }
    }

    override fun frames(context: Context): MovingPicture {
        val drawing = when (scene) {
            Scene.AURORA -> Aurora()
            Scene.WAVES -> Waves()
            Scene.BUBBLES -> Bubbles()
        }
        return MovingPicture.of(scene.width, scene.height, scene.lastsMs) { canvas, ms ->
            canvas.drawColor(page)
            drawing.draw(canvas, ms / scene.lastsMs.toFloat())
        }
    }

    private val width = scene.width.toFloat()
    private val height = scene.height.toFloat()

    private interface Drawing {
        /** At a share of the time it lasts: what comes back does it a whole number of times. */
        fun draw(canvas: Canvas, at: Float)
    }

    /** Curtains of light that wind and swell, sharp below and fading upwards. */
    private inner class Aurora : Drawing {
        private inner class Curtain(color: Int, val y: Float, val tall: Float, val seed: Float) {
            val light = strip(color)
        }

        private val curtains = listOf(
            Curtain(colors[1], 0.52f, 0.5f, 0.1f), Curtain(colors[2], 0.74f, 0.55f, 0.45f), Curtain(colors[0], 0.98f, 0.62f, 0.8f)
        )
        private val corners = FloatArray((COLUMNS + 1) * 4)
        private val shades = IntArray((COLUMNS + 1) * 2)
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        private fun strip(color: Int): Bitmap {
            val strip = Bitmap.createBitmap(1, STRIP, Bitmap.Config.ARGB_8888)
            val paint = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, STRIP.toFloat(), intArrayOf(withAlpha(color, 0f), withAlpha(color, 0.35f), withAlpha(color, 0.95f), withAlpha(color, 0f)),
                    floatArrayOf(0f, 0.5f, 0.86f, 1f), Shader.TileMode.CLAMP
                )
            }
            Canvas(strip).drawPaint(paint)
            return strip
        }

        override fun draw(canvas: Canvas, at: Float) {
            for (curtain in curtains) with(curtain) {
                for (i in 0..COLUMNS) {
                    val x = i / COLUMNS.toFloat()
                    val low = y + 0.09f * wave(x * 0.9f + at + seed) + 0.045f * wave(x * 2.1f - at * 2 + seed * 3)
                    val high = low - tall * (0.75f + 0.25f * wave(x * 1.4f - at + seed * 5))
                    val top = i * 2
                    val bottom = (COLUMNS + 1 + i) * 2
                    corners[top] = x * width
                    corners[top + 1] = high * height
                    corners[bottom] = x * width
                    corners[bottom + 1] = low * height
                    val light = withAlpha(Color.WHITE, 0.62f + 0.38f * wave(x * 1.7f + at * 2 + seed * 7))
                    shades[i] = light
                    shades[COLUMNS + 1 + i] = light
                }
                canvas.drawBitmapMesh(light, COLUMNS, 1, corners, 0, shades, 0, smooth)
            }
        }
    }

    /** One behind the other, each at a pace of its own. */
    private inner class Waves : Drawing {
        private inner class Wave(color: Int, val y: Float, val tall: Float, val long: Float, val pace: Int, val seed: Float) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, height * (y - tall), 0f, height * (y + 0.45f), withAlpha(color, 0.85f), withAlpha(color, 0.3f), Shader.TileMode.CLAMP
                )
            }
        }

        private val waves = listOf(
            Wave(colors[2], 0.3f, 0.07f, 0.8f, 1, 0.2f), Wave(colors[1], 0.48f, 0.075f, 1.1f, -1, 0.55f),
            Wave(colors[0], 0.66f, 0.07f, 0.9f, 2, 0f), Wave(colors[1], 0.84f, 0.055f, 1.3f, -2, 0.8f)
        )
        private val shape = Path()

        override fun draw(canvas: Canvas, at: Float) {
            for (wave in waves) with(wave) {
                shape.rewind()
                shape.moveTo(0f, height)
                for (i in 0..COLUMNS) {
                    val x = i / COLUMNS.toFloat()
                    val top = y + tall * (0.75f * wave(x * long + at * pace + seed) + 0.25f * wave(x * long * 2.3f - at * pace + seed * 3))
                    shape.lineTo(x * width, top * height)
                }
                shape.lineTo(width, height)
                shape.close()
                canvas.drawPath(shape, paint)
            }
        }
    }

    /** Going up as they sway, the small ones faster than their size would have them. */
    private inner class Bubbles : Drawing {
        private inner class Bubble(val x: Float, val from: Float, val radius: Float, val pace: Int, val sway: Float, val paint: Paint)

        private val bubbles = Random(SEED).run {
            val inks = colors.map { color ->
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    // Of size 1: each is drawn as large as it is. Clear in the middle, with the light at the top left.
                    shader = RadialGradient(
                        0.18f, 0.2f, 1.27f, intArrayOf(withAlpha(color, 0.12f), withAlpha(color, 0.3f), withAlpha(color, 0.95f)),
                        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                    )
                }
            }
            List(COUNT) { i ->
                // Spread out, however few they are.
                val x = (i * 0.382f + nextFloat() * 0.12f) % 1f
                Bubble(x, i / COUNT.toFloat() + nextFloat() * 0.05f, 0.03f + 0.11f * nextFloat() * nextFloat(), 1 + i % 2, nextFloat(), inks[i % inks.size])
            }
        }
        private val glint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.WHITE, if (ThemeColors.isLight(page)) 0.8f else 0.3f) }

        override fun draw(canvas: Canvas, at: Float) {
            for (bubble in bubbles) with(bubble) {
                // From under the page to over it.
                val room = 1 + radius * 2.5f
                val y = room - radius * 1.2f - (from + at * pace) % 1f * (room + radius * 0.4f)
                val saved = canvas.save()
                canvas.translate((x + 0.03f * wave(at * 3 + sway)) * width, y * height)
                canvas.scale(radius * width, radius * width)
                canvas.drawCircle(0f, 0f, 1f, paint)
                canvas.drawCircle(-0.42f, -0.45f, 0.14f, glint)
                canvas.restoreToCount(saved)
            }
        }
    }

    companion object {
        private const val COLUMNS = 24
        private const val STRIP = 64
        private const val COUNT = 18
        private const val SEED = 7

        private fun wave(turns: Float) = sin(turns * 2 * PI.toFloat())

        /** In the colors of a [palette]. */
        fun of(scene: Scene, palette: KeyboardPalette): DrawnScene {
            val accent = palette.keyEnterBg
            return DrawnScene(scene, palette.background, colors(palette.background, palette.barText, accent, palette.look.secondOf(accent)))
        }

        /** The accent, the [second] color and one next to it, for a [page] with [text] on it. */
        fun colors(page: Int, text: Int, accent: Int, second: Int): List<Int> {
            // An accent for the light is too dark to look like one.
            val isLight = ThemeColors.isLight(page)
            return listOf(accent, second, turned(accent, -40f)).map { legible(if (isLight) tone(it, 0.45f, 1f) else tone(it, 0.85f, 0.85f), page, text) }
        }

        /** As much of the [color] as leaves the [text] easy to read, or not much harder than on the [page] itself. */
        private fun legible(color: Int, page: Int, text: Int): Int {
            val enough = minOf(READABLE, contrast(page, text) * 0.75f)
            return (STEPS downTo 1).map { blend(page, color, it / STEPS.toFloat()) }.firstOrNull { contrast(it, text) >= enough } ?: page
        }

        private const val STEPS = 20
        private const val READABLE = 4.5f
    }
}
