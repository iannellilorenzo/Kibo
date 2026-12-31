package com.iannox.kibo.ui

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable

/**
 * A rounded box with a [look] in one of the [styles][UiStyle] that a plain one can not draw. It stays a [GradientDrawable] for the outline
 * views cast their shadow from and are clipped to, and for those that give it a stroke.
 */
internal class StyledBox(
    look: BoxLook,
    private var fill: Int,
    private val top: Float,
    private val bottom: Float,
    /** The color of the lines. */
    private val ink: Int,
    private val isPressed: Boolean = false,
    /** For a box that lets the page through, what fills it in another look. */
    private val fillIn: ((BoxLook) -> Int)? = null
) : GradientDrawable(), Styled {
    var look = look
        private set
    /** Whether what is in the view has to stay in the middle of the box: see [setBadge]. */
    var isBadge = false
    private val style = look.style
    private val density = Resources.getSystem().displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = RectF()
    private val shape = Path()
    private val under = Path()
    private var sheen: Shader? = null
    private var edge: Shader? = null
    /** On the dark, lines as light as the letters would be all there is to see. */
    private val line = if (Color.luminance(ink) > 0.4f) blend(ink, fill, 0.3f) else ink
    private val shade = when {
        style == UiStyle.RAISED -> blend(fill, Color.BLACK, if (Color.luminance(fill) > 0.1f) 0.35f else 0.7f)
        line == ink -> ink
        else -> blend(ink, fill, 0.55f)
    }
    private var strokeWidth = 0
    private var strokeColor = 0

    init {
        setColor(fill)
        roundCorners(top, bottom)
    }

    override fun follow(look: BoxLook) {
        if (look == this.look) return
        this.look = look
        fillIn?.let { fill = it(look) }
        setColor(fill)
        onBoundsChange(bounds)
        invalidateSelf()
    }

    override fun setStroke(width: Int, color: Int) {
        strokeWidth = width
        strokeColor = color
        super.setStroke(width, color)
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        // The room of the shadow comes out of the box, as a view can not draw out of itself: little out of a small one.
        val depth = density * if (bounds.height() < SMALL_DP * density) minOf(look.depthDp, 2) else look.depthDp
        face.set(bounds)
        under.rewind()
        when (style) {
            UiStyle.RAISED -> {
                face.bottom -= depth
                if (isPressed) face.offset(0f, depth) else under.addBox(RectF(face).apply { top += depth; bottom += depth })
            }
            UiStyle.BLOCKS -> {
                face.inset(density, density)
                face.right -= depth
                face.bottom -= depth
                if (isPressed) face.offset(depth, depth) else under.addBox(RectF(face).apply { offset(depth, depth) })
            }
            else -> {}
        }
        shape.rewind()
        shape.addBox(face)
        // Seen through a key over a photo, it would darken what the letters are read on.
        if (Color.alpha(fill) < 255) under.op(shape, Path.Op.DIFFERENCE)
        val light = if (Color.luminance(fill) > 0.4f) 1f else 0.4f
        // Fainter than the edge on the dark, where it would wash the letters out.
        val haze = light * light
        sheen = when (style) {
            UiStyle.GLASS -> LinearGradient(
                0f, face.top, 0f, face.bottom,
                intArrayOf(withAlpha(Color.WHITE, 0.45f * haze), withAlpha(Color.WHITE, 0.08f * haze), withAlpha(Color.WHITE, 0.2f * haze)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            UiStyle.RAISED -> LinearGradient(
                0f, face.top, 0f, face.bottom, withAlpha(Color.WHITE, 0.25f * light), withAlpha(Color.BLACK, 0.06f), Shader.TileMode.CLAMP
            )
            else -> null
        }
        edge = when (style) {
            // As light that comes from the top left and leaves from the other side.
            UiStyle.GLASS -> LinearGradient(
                face.left, face.top, face.right, face.bottom,
                intArrayOf(withAlpha(Color.WHITE, 0.95f * light), withAlpha(Color.WHITE, 0.15f * light), withAlpha(Color.WHITE, 0.6f * light)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
            // Only on what is up, and all that tells it on the dark, where no shadow shows.
            UiStyle.RAISED -> LinearGradient(
                0f, face.top, 0f, face.top + density * 6, withAlpha(Color.WHITE, 0.3f), withAlpha(Color.WHITE, 0f), Shader.TileMode.CLAMP
            )
            else -> null
        }
    }

    private fun Path.addBox(box: RectF) =
        addRoundRect(box, floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom), Path.Direction.CW)

    override fun draw(canvas: Canvas) {
        if (face.isEmpty) return
        if (!under.isEmpty) canvas.fill(under, shade)
        canvas.fill(shape, fill)
        sheen?.let { canvas.fill(shape, Color.BLACK, it) }
        when {
            strokeWidth > 0 -> canvas.line(strokeColor, strokeWidth.toFloat())
            style == UiStyle.GLASS -> {
                canvas.line(withAlpha(ink, 0x2B), density * 1.75f)
                canvas.line(Color.BLACK, density, edge)
            }
            style == UiStyle.OUTLINE -> canvas.line(withAlpha(ink, 0x66), density * 1.25f)
            style == UiStyle.BLOCKS -> canvas.line(line, density * 1.75f)
            else -> canvas.line(Color.BLACK, density, edge)
        }
    }

    private fun Canvas.fill(path: Path, color: Int, shader: Shader? = null) {
        paint.style = Paint.Style.FILL
        use(color, shader)
        drawPath(path, paint)
    }

    /** Inside the box, half of whose line would be cut away. */
    private fun Canvas.line(color: Int, width: Float, shader: Shader? = null) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width * 2
        use(color, shader)
        save()
        clipPath(shape)
        drawPath(shape, paint)
        restore()
    }

    /** Keys fade out of being pressed, by the alpha of the whole. */
    private fun use(color: Int, shader: Shader?) {
        paint.color = color
        paint.shader = shader
        paint.alpha = paint.alpha * alpha / 255
    }

    private companion object {
        const val SMALL_DP = 30
    }
}
