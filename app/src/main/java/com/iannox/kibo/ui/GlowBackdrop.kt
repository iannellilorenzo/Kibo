package com.iannox.kibo.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** A [page] with soft lights of the [accent] and of the colors next to it, for the glass over it to have something to show. */
internal class GlowBackdrop(private val page: Int, private val accent: Int) : Drawable() {
    private val paints = ArrayList<Paint>()

    fun isOf(page: Int, accent: Int) = page == this.page && accent == this.accent

    override fun onBoundsChange(bounds: Rect) {
        paints.clear()
        // A black page is there to stay black.
        if (bounds.isEmpty || page == Color.BLACK) return
        val strength = if (Color.luminance(page) > 0.4f) 0.55f else 0.28f
        for ((x, y, hue) in LIGHTS) {
            val color = turned(accent, hue)
            paints += Paint().apply {
                shader = RadialGradient(
                    bounds.left + bounds.width() * x, bounds.top + bounds.height() * y, maxOf(bounds.width(), bounds.height()) * REACH,
                    withAlpha(color, strength), withAlpha(color, 0f), Shader.TileMode.CLAMP
                )
                // Such a wide shade shows its steps.
                isDither = true
            }
        }
    }

    private fun turned(color: Int, degrees: Float): Int {
        val hsv = FloatArray(3).also { Color.colorToHSV(color, it) }
        hsv[0] = (hsv[0] + degrees + 360) % 360
        return Color.HSVToColor(hsv)
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(bounds)
        canvas.drawColor(page)
        for (paint in paints) canvas.drawRect(bounds, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private companion object {
        const val REACH = 0.6f

        /** Where each is, as shares of the page, and how far its hue is from the accent. */
        val LIGHTS = listOf(Triple(0.05f, 0.05f, 0f), Triple(1f, 0.4f, 55f), Triple(0.15f, 1f, -50f))
    }
}
