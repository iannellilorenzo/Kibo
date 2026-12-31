package com.iannox.kibo.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/** How far the second color of a style is from the accent, for the two to be seen together. */
internal const val SECOND_HUE = 60f

/** What boxes in this style lie on: the [page] alone, or with something of the [accent] on it. */
internal fun UiStyle.backdrop(page: Int, accent: Int): Drawable =
    if (this == UiStyle.MATERIAL) ColorDrawable(page) else StyleBackdrop(this, page, accent)

/**
 * A [page] with what goes with the boxes of a [style]: lights for the glass to let through, squared paper under lines, a desk,
 * dots as in print.
 */
internal class StyleBackdrop(private val style: UiStyle, private val page: Int, private val accent: Int) : Drawable() {
    /** What the shades are made with, in a picture this much smaller: they cost too much to be worked out at every frame. */
    private val shades = ArrayList<Paint>()
    private var shaded: Bitmap? = null
    private var pattern: Paint? = null
    private val plain = Paint().apply { color = page }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    // Not "density", which a canvas has one of.
    private val dp = Resources.getSystem().displayMetrics.density
    private val isLight = luminance(page) > 0.4f

    fun isOf(style: UiStyle, page: Int, accent: Int) = style == this.style && page == this.page && accent == this.accent

    override fun onBoundsChange(bounds: Rect) {
        shades.clear()
        shaded = null
        pattern = null
        // A black page is there to stay black.
        if (bounds.isEmpty || page == Color.BLACK) return
        when (style) {
            UiStyle.MATERIAL -> {}
            UiStyle.GLASS -> for ((x, y, hue, reach) in LIGHTS) {
                val color = turned(accent, hue)
                // An accent for the light is too dark for one.
                if (isLight) addLight(x, y, reach, tone(color, 0.4f, 1f), 0.85f) else addLight(x, y, reach, tone(color, 0.7f, 0.75f), 0.42f)
            }
            UiStyle.OUTLINE -> {
                addLight(1f, 0f, 0.8f, turned(accent, SECOND_HUE), if (isLight) 0.12f else 0.1f)
                addTile(if (isLight) squares(0.07f, 0.15f) else squares(0.06f, 0.13f))
            }
            UiStyle.RAISED -> {
                addSlope(blend(page, Color.WHITE, if (isLight) 0.45f else 0.07f), blend(page, Color.BLACK, if (isLight) 0.1f else 0.3f))
                addLight(0.5f, 0f, 0.7f, accent, 0.1f)
            }
            UiStyle.BLOCKS -> addTile(dots(if (isLight) 0.2f else 0.16f))
        }
        if (shades.isNotEmpty()) shaded = shade()
    }

    /** [x], [y] and [reach] are shares of the page. */
    private fun addLight(x: Float, y: Float, reach: Float, color: Int, strength: Float) = add(RadialGradient(
        bounds.width() * x, bounds.height() * y, maxOf(bounds.width(), bounds.height()) * reach,
        withAlpha(color, strength), withAlpha(color, 0f), Shader.TileMode.CLAMP
    ))

    private fun addSlope(top: Int, bottom: Int) =
        add(LinearGradient(0f, 0f, 0f, bounds.height().toFloat(), top, bottom, Shader.TileMode.CLAMP))

    private fun add(shader: Shader) {
        shades += Paint().apply { this.shader = shader }
    }

    private fun addTile(tile: Bitmap) {
        pattern = Paint().apply { shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    private fun shade(): Bitmap {
        val small = Bitmap.createBitmap(bounds.width() / SMALLER + 1, bounds.height() / SMALLER + 1, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        canvas.drawColor(page)
        canvas.scale(small.width / bounds.width().toFloat(), small.height / bounds.height().toFloat())
        for (paint in shades) canvas.drawRect(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat(), paint)
        return small
    }

    /** Lines all [thin] but one in [EVERY], which is [strong]. */
    private fun squares(thin: Float, strong: Float) = tile(SQUARE_DP * EVERY) { side, paint ->
        for (i in 0 until EVERY) {
            paint.color = withAlpha(accent, if (i == 0) strong else thin)
            val at = side / EVERY * i
            drawRect(at, 0f, at + dp, side, paint)
            drawRect(0f, at, side, at + dp, paint)
        }
    }

    private fun dots(strength: Float) = tile(DOTS_DP) { side, paint ->
        paint.color = withAlpha(accent, strength)
        drawCircle(side / 4, side / 4, dp * DOT_DP, paint)
        drawCircle(side * 3 / 4, side * 3 / 4, dp * DOT_DP, paint)
    }

    private fun tile(sideDp: Int, draw: Canvas.(side: Float, paint: Paint) -> Unit): Bitmap {
        val side = (sideDp * dp).roundToInt()
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { Canvas(it).draw(side.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG)) }
    }

    override fun draw(canvas: Canvas) {
        shaded?.let { canvas.drawBitmap(it, null, bounds, smooth) } ?: canvas.drawRect(bounds, plain)
        pattern?.let { canvas.drawRect(bounds, it) }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private data class Light(val x: Float, val y: Float, val hue: Float, val reach: Float)

    private companion object {
        const val SMALLER = 8
        const val SQUARE_DP = 12
        const val EVERY = 4
        const val DOTS_DP = 16
        const val DOT_DP = 1.5f

        /** Where each is, how far its hue is from the accent, and how wide it is. */
        val LIGHTS = listOf(
            Light(0.05f, 0.02f, 0f, 0.55f), Light(1f, 0.3f, 60f, 0.5f), Light(0.45f, 0.6f, 110f, 0.3f),
            Light(0f, 0.85f, -55f, 0.5f), Light(1f, 1f, 15f, 0.45f)
        )
    }
}
