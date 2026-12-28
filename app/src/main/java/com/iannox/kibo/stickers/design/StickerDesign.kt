package com.iannox.kibo.stickers.design

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** A picture turned by [quarters] of a circle, clockwise, and then [mirrored]. */
internal data class StickerTurn(val quarters: Int = 0, val mirrored: Boolean = false) {
    private val sideways get() = quarters % 2 == 1

    fun width(width: Int, height: Int) = if (sideways) height else width
    fun height(width: Int, height: Int) = if (sideways) width else height

    /** By another quarter, clockwise as it is seen. */
    fun rotated() = copy(quarters = (quarters + (if (mirrored) 3 else 1)) % 4)
    fun flipped() = copy(mirrored = !mirrored)

    /** From a picture of that size to the same one turned. */
    fun matrix(width: Int, height: Int) = Matrix().apply {
        postTranslate(-width / 2f, -height / 2f)
        postRotate(90f * quarters)
        if (mirrored) postScale(-1f, 1f)
        postTranslate(width(width, height) / 2f, height(width, height) / 2f)
    }
}

/** What is made of a picture, or of each frame of what moves, to have a sticker. */
internal data class StickerDesign(
    /** Of the picture once turned. */
    val cut: StickerCut = StickerCut.Whole,
    val turn: StickerTurn = StickerTurn(),
    val tone: StickerTone = StickerTone(),
    /** How wide the border around it is, of the sticker's longer side. */
    val borderPct: Int = 0,
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    /** What fills the square around it; 0 to leave it see-through. */
    val background: Int = 0,
    /** Around the border, if there is one too. */
    val frame: StickerFrame? = null,
    /** What a finger took away from the picture. */
    val mask: StickerMask = StickerMask(),
    /** What moves all over it, if anything. */
    val effect: StickerEffect? = null,
    /** The last ones over the others. */
    val layers: List<StickerLayer> = emptyList(),
    /** Of the picture with its border and its frame. */
    val shade: StickerShade? = null
) {
    /** Whether a picture comes out as it was. */
    val changesNothing get() = copy(borderColor = PLAIN.borderColor) == PLAIN

    /** Whether what is over it changes as it moves. */
    val overMoves get() = effect != null || layers.any { !it.timing.isAlways || it.content.moves || it.travel != null }

    /** Without the pictures in its layers that are broken, which it is slow to find out. Not for the main thread. */
    fun readable() = withoutPictures { !it.canBeRead() }

    /** Only those that [go]. */
    fun withoutPictures(go: (LayerPicture) -> Boolean = { true }) = copy(layers = layers.mapNotNull { layer ->
        if (layer.content.picture?.let(go) != true) layer else layer.content.withoutPicture()?.let { layer.copy(content = it) }
    })

    /** What of it can be made of any other picture: not which part of this one is kept. */
    fun template() = copy(cut = (cut as? StickerCut.Frame)?.let { StickerCut.Frame(it.shape) } ?: StickerCut.Whole, turn = StickerTurn(), mask = StickerMask())

    /** The [template] of another one, made of the part of the picture this one keeps. */
    fun wearing(template: StickerDesign) =
        template.copy(turn = turn, mask = mask, cut = if (template.cut is StickerCut.Frame) cut.shaped(template.cut.shape) else cut)

    private fun area(width: Int, height: Int): StickerCut.Area {
        val wide = turn.width(width, height)
        val tall = turn.height(width, height)
        // A shape around the picture is where the user wants it, whatever is left inside.
        val left = if (cut == StickerCut.Whole) mask.box(width, height) else null
        return left?.turned(turn)?.area(wide, tall) ?: cut.area(wide, tall)
    }

    private fun borderWidth(side: Float) = side * borderPct / 100

    /** What there is around the picture, on a sticker whose longer side is [side]. */
    private fun around(side: Float) = (frame?.insets(side) ?: StickerFrame.NO_INSETS).plus(borderWidth(side))
        .plus(shade?.insets(shadeUnit(side)) ?: StickerFrame.NO_INSETS)

    private fun shadeUnit(side: Float) = side / 2

    /** How large a sticker that has the shape of what it shows is, made of a picture of that size: its longer side is [side]. */
    fun size(width: Int, height: Int, side: Int): Pair<Int, Int> {
        if (background != 0) return side to side
        val area = area(width, height)
        val around = around(side.toFloat())
        val scale = minOf((side - around.across) / area.width, (side - around.down) / area.height)
        fun length(of: Float, around: Float) = (of * scale + around).roundToInt().coerceAtLeast(1)
        return length(area.width, around.across) to length(area.height, around.down)
    }

    /** How large the longer side of a picture of that size has to be to fill a sticker of [side]. */
    fun sourceSide(width: Int, height: Int, side: Int): Int {
        val area = area(width, height)
        return (side * maxOf(width, height) / maxOf(area.width, area.height)).roundToInt()
    }

    /** From the pixels of a turned picture to a sticker of [width] and [height]. */
    fun scale(width: Float, height: Float, picture: Bitmap): Float {
        val area = area(picture.width, picture.height)
        val around = around(maxOf(width, height))
        val across = (width - around.across) / area.width
        val down = (height - around.down) / area.height
        // In a sticker of its shape, rounded to whole pixels, it would leave a line of nothing on a side.
        return if (maxOf(across, down) < minOf(across, down) * 1.02f) maxOf(across, down) else minOf(across, down)
    }

    /** Where the middle of what is kept of the picture goes. */
    private fun center(width: Float, height: Float): Pair<Float, Float> {
        // A frame may be thicker on one side.
        val around = around(maxOf(width, height))
        return (width + around.left - around.right) / 2 to (height + around.top - around.bottom) / 2
    }

    /** From the pixels of the turned [picture] to where they are on a sticker. */
    private fun place(width: Float, height: Float, picture: Bitmap) = Matrix().apply {
        val area = area(picture.width, picture.height)
        val scale = scale(width, height, picture)
        val (centerX, centerY) = center(width, height)
        setScale(scale, scale)
        postTranslate(centerX - area.centerX * scale, centerY - area.centerY * scale)
    }

    /** The same from those of [picture] as it is. */
    fun placement(width: Float, height: Float, picture: Bitmap) =
        turn.matrix(picture.width, picture.height).apply { postConcat(place(width, height, picture)) }

    /** As it is at a [moment], if it moves. */
    fun draw(canvas: Canvas, width: Float, height: Float, picture: Bitmap, moment: StickerLayer.Moment? = null) {
        if (background != 0) canvas.drawColor(background)
        val area = area(picture.width, picture.height)
        val scale = scale(width, height, picture)
        val side = maxOf(width, height)
        val (centerX, centerY) = center(width, height)
        val inside = RectF(centerX, centerY, centerX, centerY).apply {
            inset(-area.width * scale / 2 - borderWidth(side), -area.height * scale / 2 - borderWidth(side))
        }
        val shape = cut.path(turn.width(picture.width, picture.height), turn.height(picture.width, picture.height)).apply { transform(place(width, height, picture)) }
        val placement = placement(width, height, picture)
        val pixels = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(placement) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = if (mask.isEmpty) pixels
        else ComposeShader(pixels, mask.shader(picture.width, picture.height, placement), PorterDuff.Mode.DST_IN)
        fun drawPicture(canvas: Canvas) {
            frame?.drawBehind(canvas, inside, side)
            if (borderPct > 0) drawBorder(canvas, shape, borderWidth(side), paint, isSolid = !picture.hasAlpha() && mask.isEmpty)
            paint.colorFilter = tone.colorFilter()
            canvas.drawPath(shape, paint)
            frame?.drawOver(canvas, inside, side)
        }
        if (shade == null) drawPicture(canvas) else {
            val framed = (frame?.insets(side) ?: StickerFrame.NO_INSETS).run {
                RectF(inside.left - left, inside.top - top, inside.right + right, inside.bottom + bottom)
            }
            shade.draw(canvas, framed, shadeUnit(side), draw = ::drawPicture)
        }
        val effect = effect ?: return drawLayers(canvas, width, height, moment)
        if (effect.overLayers) drawLayers(canvas, width, height, moment)
        if (effect.inside) {
            canvas.saveLayer(null, null)
            effect.draw(canvas, width, height, moment)
            paint.colorFilter = null
            canvas.saveLayer(null, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
            canvas.drawPath(shape, paint)
            canvas.restore()
            canvas.restore()
        } else {
            effect.draw(canvas, width, height, moment)
        }
        if (!effect.overLayers) drawLayers(canvas, width, height, moment)
    }

    private fun drawLayers(canvas: Canvas, width: Float, height: Float, moment: StickerLayer.Moment?) {
        for (layer in layers) layer.draw(canvas, width, height, moment)
    }

    private fun drawBorder(canvas: Canvas, shape: Path, border: Float, picture: Paint, isSolid: Boolean) {
        if (isSolid) {
            canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderColor
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = 2 * border
                strokeJoin = Paint.Join.ROUND
            })
            return
        }
        // Its own shape in one color, moved all around: it follows a picture with see-through parts.
        picture.colorFilter = PorterDuffColorFilter(borderColor, PorterDuff.Mode.SRC_IN)
        for (i in 0 until BORDER_STEPS) {
            val angle = 2 * PI.toFloat() * i / BORDER_STEPS
            canvas.save()
            canvas.translate(border * cos(angle), border * sin(angle))
            canvas.drawPath(shape, picture)
            canvas.restore()
        }
    }

    companion object {
        private const val BORDER_STEPS = 32
        val BORDERS_PCT = 0..20
        val PLAIN = StickerDesign()
    }
}
