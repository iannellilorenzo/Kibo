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
import android.os.Build
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * A rounded box with a [look] in one of the [styles][UiStyle] that a plain one can not draw. It stays a [GradientDrawable] for the outline
 * views cast their shadow from and are clipped to, and for those that give it a stroke.
 */
internal class StyledBox(
    look: BoxLook,
    private var fill: Int,
    private val top: Float,
    private val bottom: Float,
    /** The color of what is written, which lines and shadows go with. */
    ink: Int,
    /** The color of the lines, where they are all there is of a box. */
    private val accent: Int,
    private val isPressed: Boolean = false,
    /** For what other boxes are in, or what is written in: thick ones are up, and this is not. */
    isSunken: Boolean = false,
    /** For a box that lets the page through, what fills it in another look. */
    private val fillIn: ((BoxLook) -> Int)? = null
) : GradientDrawable(), Styled {
    var look = look
        private set
    private val spot = PlaceOnPage()
    /** Whether what is in the view has to stay in the middle of the box: see [setBadge]. */
    var isBadge = false
    private val density = Resources.getSystem().displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = RectF()
    private val shape = Path()
    private val under = Path()
    private val lineBox = RectF()
    private val linePath = Path()
    // For good: all that [follow] changes of the fill is how much it lets through.
    private val isLight = luminance(fill) > 0.4f
    private val material = when (look.style) {
        UiStyle.GLASS -> Glass()
        UiStyle.RAISED -> if (isSunken) Well() else Keycap()
        UiStyle.BLOCKS -> Block(ink)
        UiStyle.OUTLINE, UiStyle.MATERIAL -> Lines()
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

    /** For a box in a window of its own, at [x], [y] over [floor]: the glass has nothing else to show. */
    fun floatOver(floor: View, x: Float, y: Float) {
        spot.floatOver(floor, x, y)
        Afloat.add(this)
        invalidateSelf()
    }

    /** What it [floats over][floatOver], if it does. */
    val floor get() = spot.floor

    /** Where the [light][GlassShine] is, in the window it is seen in or floats over. */
    private fun lightTurn() = GlassShine.turnOver(spot.floor ?: holderOf(this))

    override fun setStroke(width: Int, color: Int) {
        strokeWidth = width
        strokeColor = color
        super.setStroke(width, color)
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        face.set(bounds)
        under.rewind()
        // The room of the shadow comes out of the box, as a view can not draw out of itself: little out of a small one.
        material.place(depth = density * if (isSmall) minOf(look.depthDp, 2) else look.depthDp)
        shape.rewind()
        shape.addBox(face)
        // Seen through a key over a photo, it would darken what the letters are read on.
        if (Color.alpha(fill) < 255) under.op(shape, Path.Op.DIFFERENCE)
        material.shade()
    }

    private val isSmall get() = bounds.height() < SMALL_DP * density

    private fun Path.addBox(box: RectF, inset: Float = 0f) {
        val top = (top - inset).coerceAtLeast(0f)
        val bottom = (bottom - inset).coerceAtLeast(0f)
        addRoundRect(box, floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom), Path.Direction.CW)
    }

    override fun draw(canvas: Canvas) {
        if (face.isEmpty) return
        material.drawUnder(canvas)
        if (!material.drawBody(canvas)) {
            canvas.fill(shape, fill)
            material.drawSurface(canvas)
        }
        if (strokeWidth > 0) canvas.line(strokeColor, strokeWidth.toFloat()) else material.drawEdge(canvas)
    }

    /** What a style does with the [face], drawn from the bottom up. */
    private abstract inner class Material {
        /** Moves the [face] out of the way of what is [under] it. */
        open fun place(depth: Float) {}
        /** Makes the shaders of the [face] where it is now. */
        open fun shade() {}
        open fun drawUnder(canvas: Canvas) {}
        /** The whole [face], for what is not just its color with a [surface][drawSurface]; false if it is. */
        open fun drawBody(canvas: Canvas) = false
        open fun drawSurface(canvas: Canvas) {}
        abstract fun drawEdge(canvas: Canvas)

        /** Down the [face] or across it, [turned][turn] by some degrees. */
        protected fun slope(vararg stops: Pair<Float, Int>, isDiagonal: Boolean = false, turn: Float = 0f): Shader {
            val angle = (if (isDiagonal) atan2(face.height(), face.width()) else PI.toFloat() / 2) + turn * PI.toFloat() / 180
            val wide = face.width() / 2
            val tall = face.height() / 2
            // From side to side, whichever way it goes.
            val reach = abs(cos(angle)) * wide + abs(sin(angle)) * tall
            val x = cos(angle) * reach
            val y = sin(angle) * reach
            return LinearGradient(
                face.centerX() - x, face.centerY() - y, face.centerX() + x, face.centerY() + y,
                IntArray(stops.size) { stops[it].second }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP
            )
        }
    }

    /** Clear as a drop of water: it bends what is behind its rim, catches the light on two corners, and lights up under a finger. */
    private inner class Glass : Material() {
        private var rim: Shader? = null
        private var edge: Shader? = null
        private var turn = 0f
        private var isBent = false

        override fun place(depth: Float) {
            // A finger has it swell over its shadow.
            if (isPressed) return
            face.inset(density, density * 0.5f)
            face.bottom -= density * 1.5f
            under.addBox(RectF(face).apply { inset(-density * 0.5f, 0f); offset(0f, density * 1.5f) })
            under.op(Path().apply { addBox(face) }, Path.Op.DIFFERENCE)
        }

        override fun shade() {
            val light = if (isLight) 1f else 0.5f
            fun white(share: Float) = withAlpha(Color.WHITE, share)
            turn = lightTurn()
            rim = slope(0f to white(0.16f * light), 0.4f to white(0.02f), 0.6f to white(0.02f), 1f to white(0.12f * light), isDiagonal = true, turn = turn)
            edge = slope(
                0f to white(light), 0.25f to white(0.45f * light), 0.5f to white(0.12f * light), 0.75f to white(0.35f * light), 1f to white(0.85f * light),
                isDiagonal = true, turn = turn
            )
        }

        override fun drawUnder(canvas: Canvas) {
            if (turn != lightTurn()) shade()
            canvas.fill(under, withAlpha(Color.BLACK, if (isLight) 0.12f else 0.3f))
        }

        override fun drawBody(canvas: Canvas): Boolean {
            isBent = false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !canvas.isHardwareAccelerated || top != bottom) return false
            val page = spot.find(this@StyledBox) ?: return false
            val picture = page.picture(look.frostPct) ?: return false
            val rim = density * if (isSmall) 5 else 9
            // Its fill lets nothing through, for when there is nothing to see.
            val tint = if (spot.isFloating) withAlpha(fill, 1 - minOf(look.clearPct, MOST_CLEAR_FLOATING) / 100f) else fill
            canvas.fill(shape, Color.BLACK, Lens.over(picture, spot.x + page.pageX, spot.y + page.pageY, face, top, rim, look.bendPct / 100f, tint, if (isLight) 0.7f else 0.35f, turn))
            isBent = true
            return true
        }

        override fun drawEdge(canvas: Canvas) {
            // Fades in from the edge, as the lens has it by itself.
            if (!isSmall && !isBent) for (step in 1..RIM_STEPS) canvas.line(Color.BLACK, density * 1.5f * step, rim)
            // On the light, white edges alone would not tell it from the page.
            canvas.line(if (isLight) withAlpha(Color.BLACK, 0.07f) else withAlpha(accent, 0.1f), density * 1.5f)
            canvas.line(Color.BLACK, density, edge)
        }
    }

    /** One of a keyboard on a desk: its side shows under it, and what is pressed is a shallow bowl on top. */
    private inner class Keycap : Material() {
        private val isDeep = luminance(fill) <= 0.1f
        private val side = blend(fill, Color.BLACK, if (isDeep) 0.6f else 0.34f)
        private val rim = Path()
        private var bowl: Shader? = null
        private var light: Shader? = null

        override fun place(depth: Float) {
            face.bottom -= depth
            if (isPressed) face.offset(0f, depth) else under.addBox(RectF(face).apply { top += depth; bottom += depth })
        }

        override fun shade() {
            rim.rewind()
            if (!isSmall) {
                val bowlBox = RectF(face).apply { inset(density * 3, density * 1.5f); bottom -= density * 2 }
                rim.addPath(shape)
                rim.op(Path().apply { addBox(bowlBox, inset = density * 3) }, Path.Op.DIFFERENCE)
            }
            bowl = slope(0f to withAlpha(Color.WHITE, if (isLight) 0.3f else 0.03f), 1f to withAlpha(if (isLight) Color.BLACK else Color.WHITE, 0.07f))
            light = LinearGradient(
                0f, face.top, 0f, face.top + density * 6,
                withAlpha(Color.WHITE, if (isLight) 0.75f else 0.3f), withAlpha(Color.WHITE, 0f), Shader.TileMode.CLAMP
            )
        }

        override fun drawUnder(canvas: Canvas) = canvas.fill(under, side)

        override fun drawSurface(canvas: Canvas) {
            canvas.fill(shape, Color.BLACK, bowl)
            canvas.fill(rim, withAlpha(Color.BLACK, if (isDeep) 0.25f else 0.08f))
        }

        // All that tells it is up on the dark, where no shadow shows.
        override fun drawEdge(canvas: Canvas) = canvas.line(Color.BLACK, density, light)
    }

    /** Dug in the desk, with the shadow of its edge at the top. */
    private inner class Well : Material() {
        private var shadow: Shader? = null

        override fun shade() {
            val dark = if (isLight) 0.16f else 0.45f
            shadow = LinearGradient(
                0f, face.top, 0f, face.top + density * 7, withAlpha(Color.BLACK, dark), withAlpha(Color.BLACK, 0.04f), Shader.TileMode.CLAMP
            )
        }

        override fun drawSurface(canvas: Canvas) = canvas.fill(shape, Color.BLACK, shadow)
        override fun drawEdge(canvas: Canvas) = canvas.line(withAlpha(Color.BLACK, 0.14f), density)
    }

    /** Cut out of paper, with a line all around and a shadow as sharp as the box. */
    private inner class Block(ink: Int) : Material() {
        // On the dark, lines as light as the letters would be all there is to see.
        private val isDark = luminance(ink) > 0.4f
        private val line = if (isDark) blend(ink, fill, 0.3f) else ink
        private val shade = if (isDark) blend(ink, fill, 0.55f) else ink

        override fun place(depth: Float) {
            face.inset(density, density)
            face.right -= depth
            face.bottom -= depth
            if (isPressed) face.offset(depth, depth) else under.addBox(RectF(face).apply { offset(depth, depth) })
        }

        override fun drawUnder(canvas: Canvas) = canvas.fill(under, shade)
        override fun drawEdge(canvas: Canvas) = canvas.line(line, density * 1.75f)
    }

    /** A line that turns from one color to another, with some of its light in the box; a box all of the first has one within. */
    private inner class Lines : Material() {
        private val isFull = contrast(opaque(fill), opaque(accent)) < 1.2f
        private var edge: Shader? = null
        private var glow: Shader? = null

        override fun shade() {
            // Pale as they are for the dark, accents would be as white as the letters.
            val first = if (isLight) accent else tone(accent, 0.5f, 1f)
            val second = look.secondOf(first)
            edge = slope(0f to first, 1f to second, isDiagonal = true)
            val strength = if (isLight) 0.035f else 0.07f
            glow = slope(0f to withAlpha(first, strength), 1f to withAlpha(second, strength), isDiagonal = true)
        }

        override fun drawEdge(canvas: Canvas) {
            if (isFull) {
                if (!isSmall) canvas.line(withAlpha(readableOn(opaque(fill)), 0x99), density, inset = density * 3)
                return
            }
            for (step in 1..GLOW_STEPS) canvas.line(Color.BLACK, density * (1 + step * 1.4f), glow)
            canvas.line(Color.BLACK, density * 1.4f, edge)
        }
    }

    private fun Canvas.fill(path: Path, color: Int, shader: Shader? = null) {
        if (path.isEmpty) return
        paint.style = Paint.Style.FILL
        use(color, shader)
        drawPath(path, paint)
    }

    /** Around the box, [inset] in it. Not cut out of a wider one: that is slow, and all keys are drawn anew as one is pressed. */
    private fun Canvas.line(color: Int, width: Float, shader: Shader? = null, inset: Float = 0f) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        use(color, shader)
        val middle = inset + width / 2
        lineBox.set(face)
        lineBox.inset(middle, middle)
        val most = minOf(face.width(), face.height()) / 2
        if (top == bottom) {
            val radius = (minOf(top, most) - middle).coerceAtLeast(0f)
            return drawRoundRect(lineBox, radius, radius, paint)
        }
        linePath.rewind()
        linePath.addBox(lineBox, middle)
        drawPath(linePath, paint)
    }

    /** Keys fade out of being pressed, by the alpha of the whole. */
    private fun use(color: Int, shader: Shader?) {
        paint.color = color
        paint.shader = shader
        paint.alpha = paint.alpha * alpha / 255
    }

    private companion object {
        const val SMALL_DP = 30
        const val GLOW_STEPS = 5
        const val RIM_STEPS = 4
        /** What is on a small window goes away soon, and has to be read at once. */
        const val MOST_CLEAR_FLOATING = 50
    }
}
