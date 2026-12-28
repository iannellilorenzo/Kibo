package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.iannox.kibo.R
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.opaque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What there is inside the letters of a [StickerText], besides their color. */
internal sealed interface TextFill {
    /** The one color that is most like it, on letters of [color]: what goes around them has to stand out. */
    fun likeness(color: Int): Int = color

    /** For letters of [color] and [textSize] that take up [area]; null if that color is all there is. */
    fun paint(color: Int, area: TextBend.Box, textSize: Float): Filling? = null

    /** [place] is where [shader] goes, which each letter of a curved text has to undo its own turn from. */
    class Filling(val shader: Shader, private val place: Matrix = Matrix()) {
        private val moved = Matrix()

        init {
            shader.setLocalMatrix(place)
        }

        /** For what is drawn after moving to [x] and [y], and turning there by [degrees]. */
        fun follow(x: Float, y: Float, degrees: Float) {
            moved.set(place)
            moved.postTranslate(-x, -y)
            moved.postRotate(-degrees)
            shader.setLocalMatrix(moved)
        }
    }

    data object Plain : TextFill

    /** [angle] is where it goes, in degrees: 0 to the right, 90 down. */
    data class Gradient(val colors: List<Int>, val angle: Int = 90) : TextFill {
        override fun likeness(color: Int) = colors.reduceIndexed { i, all, one -> blend(all, one, 1f / (i + 1)) }

        override fun paint(color: Int, area: TextBend.Box, textSize: Float): Filling {
            val across = cos(angle * PI.toFloat() / 180)
            val down = sin(angle * PI.toFloat() / 180)
            // From a corner to the other, whichever way it goes.
            val reach = (abs(area.width * across) + abs(area.height * down)).coerceAtLeast(1f) / 2
            return Filling(LinearGradient(
                area.centerX - across * reach, area.centerY - down * reach, area.centerX + across * reach, area.centerY + down * reach,
                colors.toIntArray(), null, Shader.TileMode.CLAMP
            ))
        }

        companion object {
            val COLORS = 2..8
        }
    }

    /** Drawn in [ink] over the color of the letters. */
    data class Pattern(val kind: Kind, val ink: Int, val sizePct: Int = 100) : TextFill {
        enum class Kind(val label: Int) {
            STRIPES(R.string.pattern_stripes),
            DOTS(R.string.pattern_dots),
            CHECKS(R.string.pattern_checks),
            HEARTS(R.string.pattern_hearts),
            STARS(R.string.pattern_stars)
        }

        override fun paint(color: Int, area: TextBend.Box, textSize: Float): Filling {
            // Of whole pixels, or a line would show between one tile and the next.
            val side = (textSize * 0.4f * sizePct / 100).roundToInt().coerceIn(4, 512)
            val tile = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            drawTile(Canvas(tile).apply { drawColor(color) }, side.toFloat())
            return Filling(BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT), Matrix().apply {
                setTranslate(area.centerX, area.centerY)
            })
        }

        private fun drawTile(canvas: Canvas, side: Float) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
            val half = side / 2
            fun shapes(shape: StickerCut.FrameShape) {
                val wide = (side * 0.44f).roundToInt().coerceAtLeast(1)
                val one = StickerCut.Frame(shape).path(wide, wide)
                for (middle in listOf(side / 4, side * 3 / 4)) canvas.drawPath(Path(one).apply { offset(middle - wide / 2f, middle - wide / 2f) }, paint)
            }
            when (kind) {
                Kind.STRIPES -> {
                    fun stripe(vararg points: Float) = canvas.drawPath(Path().apply {
                        moveTo(points[0], points[1])
                        for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
                        close()
                    }, paint)
                    stripe(0f, 0f, half, 0f, 0f, half)
                    stripe(side, 0f, side, half, half, side, 0f, side)
                }
                Kind.DOTS -> for ((x, y) in listOf(half to half, 0f to 0f, side to 0f, 0f to side, side to side)) canvas.drawCircle(x, y, side * 0.2f, paint)
                Kind.CHECKS -> {
                    canvas.drawRect(0f, 0f, half, half, paint)
                    canvas.drawRect(half, half, side, side, paint)
                }
                Kind.HEARTS -> shapes(StickerCut.FrameShape.HEART)
                Kind.STARS -> shapes(StickerCut.FrameShape.STAR)
            }
        }

        companion object {
            val SIZES_PCT = 50..300
        }
    }

    /** As large as the whole text, or [zoom] times more: seen from one edge of it, 0, to the other, 1. */
    data class Photo(val picture: LayerPicture, val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f) : TextFill {
        override fun likeness(color: Int) = opaque(Bitmap.createScaledBitmap(picture.at(0), 1, 1, true).getPixel(0, 0))

        override fun paint(color: Int, area: TextBend.Box, textSize: Float): Filling {
            val shown = picture.at(0)
            val scale = maxOf(area.width / shown.width, area.height / shown.height) * zoom
            return Filling(BitmapShader(shown, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP), Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    area.left + (area.width - shown.width * scale) * x,
                    area.top + (area.height - shown.height * scale) * y
                )
            })
        }

        companion object {
            const val MAX_ZOOM = 5f
        }
    }
}
