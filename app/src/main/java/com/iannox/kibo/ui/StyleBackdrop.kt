package com.iannox.kibo.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/** What boxes with this look lie on: the [page] alone, or with something of the [accent] on it. */
internal fun BoxLook.backdrop(page: Int, accent: Int): Drawable =
    if (style == UiStyle.MATERIAL) ColorDrawable(page) else StyleBackdrop(this, page, accent)

/**
 * A [page] with what goes with boxes that have this [look]: lights and folds of silk for the glass to bend, squared paper under
 * lines, a desk, dots as in print.
 */
internal class StyleBackdrop(private var look: BoxLook, private val page: Int, private val accent: Int) : Drawable(), Styled, Bendable {
    /** Each with the shape it fills, null for the whole page. */
    private val shades = ArrayList<Pair<Path?, Paint>>()
    /** The page with its [shades], which cost too much to be worked out at every frame. */
    private var shaded: SmallPicture? = null
    override fun picture(frostPct: Int) = shaded?.shader(frostPct)
    private var pattern: Paint? = null

    /** Runs as the view this is the background of shows and goes. */
    var onSeen: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            // Until the view tells.
            setVisible(false, false)
        }

    private val plain = Paint().apply { color = page }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    // Not "density", which a canvas has one of.
    private val dp = Resources.getSystem().displayMetrics.density
    private val isLight = luminance(page) > 0.4f

    /** How much of all of it there is. */
    private val share get() = look.backdropPct / 100f

    fun isOf(look: BoxLook, page: Int, accent: Int) = isAsIn(look) && page == this.page && accent == this.accent

    /** The rest of a look is about the boxes alone. */
    private fun isAsIn(look: BoxLook) =
        look.style == this.look.style && look.backdropPct == this.look.backdropPct && look.second == this.look.second

    override fun follow(look: BoxLook) {
        if (isAsIn(look)) return
        this.look = look
        onBoundsChange(bounds)
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        shades.clear()
        shaded = null
        pattern = null
        // A black page is there to stay black.
        if (bounds.isEmpty || page == Color.BLACK || look.backdropPct == 0) return
        val second = look.secondOf(accent)
        when (look.style) {
            UiStyle.MATERIAL -> {}
            UiStyle.GLASS -> {
                // An accent for the light is too dark for one.
                fun lit(color: Int) = if (isLight) tone(color, 0.38f, 1f) else tone(color, 0.75f, 0.75f)
                val light = if (isLight) 0.6f else 0.32f
                addLight(0.05f, 0.02f, 0.55f, lit(accent), light)
                addLight(1f, 0.3f, 0.5f, lit(second), light)
                addLight(0f, 0.9f, 0.5f, lit(turned(accent, -40f)), light)
                addLight(1f, 1f, 0.45f, lit(accent), light)
                val silk = if (isLight) 0.5f else 0.34f
                // In a bar they would be crushed.
                if (bounds.height() > bounds.width() / 2) {
                    addFold(0.2f, 0.62f, lit(second), silk)
                    addFold(0.66f, 0.3f, lit(accent), silk)
                    addFold(0.95f, 0.72f, lit(turned(second, 30f)), silk)
                }
            }
            UiStyle.OUTLINE -> {
                addLight(1f, 0f, 0.8f, second, if (isLight) 0.12f else 0.1f)
                addTile(if (isLight) squares(0.07f, 0.15f) else squares(0.06f, 0.13f))
            }
            UiStyle.RAISED -> {
                addSlope(blend(page, Color.WHITE, share * if (isLight) 0.45f else 0.07f), blend(page, Color.BLACK, share * if (isLight) 0.1f else 0.3f))
                addLight(0.5f, 0f, 0.7f, accent, 0.1f)
            }
            UiStyle.BLOCKS -> addTile(dots(if (isLight) 0.2f else 0.16f))
        }
        if (shades.isNotEmpty()) shaded = SmallPicture(bounds.width(), bounds.height(), SMALLER) { canvas ->
            canvas.drawColor(page)
            for ((shape, paint) in shades) if (shape == null) canvas.drawPaint(paint) else canvas.drawPath(shape, paint)
        }
    }

    /** [x], [y] and [reach] are shares of the page. */
    private fun addLight(x: Float, y: Float, reach: Float, color: Int, strength: Float) = add(RadialGradient(
        bounds.width() * x, bounds.height() * y, maxOf(bounds.width(), bounds.height()) * reach,
        withAlpha(color, strength * share), withAlpha(color, 0f), Shader.TileMode.CLAMP
    ))

    /** A fold of silk that goes from [left] to [right], shares of the height: sharp above, which is what glass has to bend. */
    private fun addFold(left: Float, right: Float, color: Int, strength: Float) {
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        val deep = height * FOLD_DEPTH
        val swing = height * FOLD_SWING
        val shape = Path().apply {
            moveTo(0f, height * left)
            cubicTo(width * 0.35f, height * left - swing, width * 0.6f, height * right + swing, width, height * right)
            lineTo(width, height * right + deep)
            cubicTo(width * 0.6f, height * right + swing + deep, width * 0.35f, height * left - swing + deep, 0f, height * left + deep)
            close()
        }
        // Across it, however steep it is.
        val slant = (right - left) * height / width
        val x = -slant / (1 + slant * slant) * deep
        val y = deep / (1 + slant * slant)
        val middle = height * (left + right) / 2
        add(LinearGradient(
            width / 2, middle, width / 2 + x, middle + y, withAlpha(color, strength * share), withAlpha(color, 0f), Shader.TileMode.CLAMP
        ), shape)
    }

    private fun addSlope(top: Int, bottom: Int) =
        add(LinearGradient(0f, 0f, 0f, bounds.height().toFloat(), top, bottom, Shader.TileMode.CLAMP))

    private fun add(shader: Shader, shape: Path? = null) {
        shades += shape to Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
    }

    private fun addTile(tile: Bitmap) {
        pattern = Paint().apply { shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    /** Lines all [thin] but one in [EVERY], which is [strong]. */
    private fun squares(thin: Float, strong: Float) = tile(SQUARE_DP * EVERY) { side, paint ->
        for (i in 0 until EVERY) {
            paint.color = withAlpha(accent, share * if (i == 0) strong else thin)
            val at = side / EVERY * i
            drawRect(at, 0f, at + dp, side, paint)
            drawRect(0f, at, side, at + dp, paint)
        }
    }

    private fun dots(strength: Float) = tile(DOTS_DP) { side, paint ->
        paint.color = withAlpha(accent, strength * share)
        drawCircle(side / 4, side / 4, dp * DOT_DP, paint)
        drawCircle(side * 3 / 4, side * 3 / 4, dp * DOT_DP, paint)
    }

    private fun tile(sideDp: Int, draw: Canvas.(side: Float, paint: Paint) -> Unit): Bitmap {
        val side = (sideDp * dp).roundToInt()
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { Canvas(it).draw(side.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG)) }
    }

    override fun draw(canvas: Canvas) {
        shaded?.let { canvas.drawBitmap(it.bitmap, null, bounds, smooth) } ?: canvas.drawRect(bounds, plain)
        pattern?.let { canvas.drawRect(bounds, it) }
    }

    override fun setVisible(visible: Boolean, restart: Boolean) = super.setVisible(visible, restart).also { if (it) onSeen?.invoke(visible) }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private companion object {
        const val SMALLER = 4
        const val SQUARE_DP = 12
        const val EVERY = 4
        const val DOTS_DP = 16
        const val DOT_DP = 1.5f

        /** Shares of the height: how far down a fold fades, and how much it winds. */
        const val FOLD_DEPTH = 0.3f
        const val FOLD_SWING = 0.09f
    }
}
