package com.iannox.kibo.pictures

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.ui.dp
import kotlin.math.hypot

/** The [picture] under the fingers: one of them does what [tool] is for, two make it larger and move it. */
@SuppressLint("ViewConstructor")
internal class RetouchView(
    context: Context,
    val picture: Bitmap,
    /** To go on with, if there is one. */
    draft: Retouch?,
    /** Asks for the words to write there, or for others in place of these. */
    private val askWords: (Retouch.Words) -> Unit,
    private val onChange: () -> Unit
) : View(context) {
    private val past = ArrayList(draft?.past().orEmpty())
    val canUndo get() = past.isNotEmpty()

    /** With what the finger is doing, which is not in [past] until it lifts. */
    var retouch = draft ?: Retouch(picture.width, picture.height)
        private set
    private var before = retouch

    var tool = Retouch.Tool.COVER
        set(value) {
            if (field == value) return
            field = value
            // Another part of the picture may be on show.
            zoom.reset()
            invalidate()
        }

    private val fit = Matrix()
    private val zoom = Matrix()
    private val toPicture = Matrix()
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private var finger = -1
    private var startX = 0f
    private var startY = 0f
    private var isTap = false
    private var grip: Retouch.Grip? = null
    private var stroke: Stroke? = null
    private var held: Retouch.Words? = null
    private var lastSpan = 1f
    private var lastX = 0f
    private var lastY = 0f

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val point = FloatArray(2)

    fun undo() {
        // Or a finger still down would bring it back.
        finger = -1
        retouch = past.removeLastOrNull() ?: return
        settle()
    }

    /** [new] in place of [old], or one more without it; one with no text goes away. */
    fun write(old: Retouch.Words, new: Retouch.Words) {
        before = retouch
        val others = retouch.marks.filter { it !== old }
        retouch = retouch.copy(marks = if (new.text.isBlank()) others else others + new)
        keep()
    }

    private fun keep() {
        if (retouch != before) past += before
        settle()
    }

    private fun settle() {
        before = retouch
        invalidate()
        onChange()
    }

    private fun matrix(): Matrix {
        val edge = context.dp(16).toFloat()
        val seen = if (tool == Retouch.Tool.CROP) Retouch.Crop(0f, 0f, picture.width.toFloat(), picture.height.toFloat()) else retouch.crop
        val scale = minOf((width - 2 * edge) / seen.width, (height - 2 * edge) / seen.height).coerceAtLeast(0.001f)
        fit.setTranslate(-(seen.left + seen.right) / 2, -(seen.top + seen.bottom) / 2)
        fit.postScale(scale, scale)
        fit.postTranslate(width / 2f, height / 2f)
        fit.postConcat(zoom)
        return fit
    }

    override fun onDraw(canvas: Canvas) {
        val matrix = matrix()
        val pixel = 1 / matrix.mapRadius(1f)
        canvas.concat(matrix)
        val crop = retouch.crop
        if (tool != Retouch.Tool.CROP) canvas.clipRect(crop.left, crop.top, crop.right, crop.bottom)
        canvas.drawBitmap(picture, 0f, 0f, filtered)
        canvas.save()
        canvas.clipRect(0, 0, picture.width, picture.height)
        for (mark in retouch.marks) mark.draw(canvas)
        canvas.restore()
        if (tool == Retouch.Tool.CROP) drawCrop(canvas, crop, pixel)
    }

    private fun drawCrop(canvas: Canvas, crop: Retouch.Crop, pixel: Float) {
        canvas.save()
        canvas.clipOutRect(crop.left, crop.top, crop.right, crop.bottom)
        canvas.drawRect(0f, 0f, picture.width.toFloat(), picture.height.toFloat(), shade)
        canvas.restore()
        // The dark one shows on a light picture, and the light one on a dark picture.
        for ((color, width) in listOf(Color.BLACK to 4, Color.WHITE to 2)) {
            frame.color = color
            frame.strokeWidth = context.dp(width) * pixel
            canvas.drawRect(crop.left, crop.top, crop.right, crop.bottom, frame)
        }
        val arm = minOf(context.dp(22) * pixel, crop.width / 3, crop.height / 3)
        for ((color, width) in listOf(Color.BLACK to 7, Color.WHITE to 5)) {
            frame.color = color
            frame.strokeWidth = context.dp(width) * pixel
            for ((x, inX) in listOf(crop.left to arm, crop.right to -arm)) for ((y, inY) in listOf(crop.top to arm, crop.bottom to -arm)) {
                canvas.drawLine(x, y, x + inX, y, frame)
                canvas.drawLine(x, y, x, y + inY, frame)
            }
        }
    }

    // Nothing to click: there is no pointing at a part of a picture without a finger.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finger = event.getPointerId(0)
                start(event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Two fingers never land together: what the first one began was not meant.
                finger = -1
                retouch = before
                if (event.pointerCount == 2) follow(event)
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 2) {
                enlarge(event)
            } else {
                val i = event.findPointerIndex(finger)
                if (i != -1) {
                    for (h in 0 until event.historySize) go(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                    go(event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP -> if (finger != -1) end()
            MotionEvent.ACTION_CANCEL -> {
                finger = -1
                retouch = before
            }
        }
        invalidate()
        return true
    }

    private fun toPicture(x: Float, y: Float): FloatArray {
        matrix().invert(toPicture)
        point[0] = x
        point[1] = y
        toPicture.mapPoints(point)
        return point
    }

    private fun reach(dp: Int) = context.dp(dp) / matrix().mapRadius(1f)

    private fun start(viewX: Float, viewY: Float) {
        val (x, y) = toPicture(viewX, viewY)
        startX = x
        startY = y
        lastX = viewX
        lastY = viewY
        isTap = true
        stroke = null
        grip = if (tool == Retouch.Tool.CROP) retouch.crop.gripAt(x, y, reach(28)) else null
        held = if (tool == Retouch.Tool.WORDS) retouch.marks.filterIsInstance<Retouch.Words>().lastOrNull { it.isUnder(x, y, reach(12)) } else null
    }

    private fun go(viewX: Float, viewY: Float) {
        if (isTap && hypot(viewX - lastX, viewY - lastY) < slop) return
        val (x, y) = toPicture(viewX, viewY)
        val first = isTap
        isTap = false
        val size = RetouchSettings.RETOUCH_SIZE.get(context)
        val color = RetouchSettings.RETOUCH_COLOR.get(context)
        when (tool) {
            Retouch.Tool.CROP -> grip?.let {
                retouch = before.copy(crop = before.crop.dragged(it, x - startX, y - startY, picture.width, picture.height))
            }
            Retouch.Tool.COVER -> add(Retouch.Cover(startX, startY, x, y, RetouchSettings.RETOUCH_COVER.get(context)))
            Retouch.Tool.ARROW -> add(Retouch.Arrow(startX, startY, x, y, color, retouch.lineWidth(tool, size)))
            Retouch.Tool.PEN, Retouch.Tool.HIGHLIGHTER -> {
                if (first) {
                    val brush = if (tool == Retouch.Tool.PEN) Brush.PEN else Brush.HIGHLIGHTER
                    stroke = Stroke(color, retouch.lineWidth(tool, size), brush).also {
                        it.add(startX, startY)
                        add(Retouch.Line(it))
                    }
                }
                stroke?.add(x, y)
            }
            Retouch.Tool.WORDS -> held?.let { words ->
                val moved = words.copy(x = words.x + x - startX, y = words.y + y - startY)
                retouch = before.copy(marks = before.marks.map { if (it === words) moved else it })
            }
        }
    }

    private fun add(mark: Retouch.Mark) {
        retouch = before.copy(marks = before.marks + mark)
    }

    private fun end() {
        finger = -1
        if (isTap && tool == Retouch.Tool.WORDS) {
            val size = retouch.wordsSize(RetouchSettings.RETOUCH_SIZE.get(context))
            return askWords(held ?: Retouch.Words("", startX, startY, size, RetouchSettings.RETOUCH_COLOR.get(context)))
        }
        keep()
    }

    private fun follow(event: MotionEvent) {
        lastSpan = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(1f)
        lastX = (event.getX(0) + event.getX(1)) / 2
        lastY = (event.getY(0) + event.getY(1)) / 2
    }

    private fun enlarge(event: MotionEvent) {
        val fromX = lastX
        val fromY = lastY
        val fromSpan = lastSpan
        follow(event)
        val now = zoom.mapRadius(1f)
        val by = (now * lastSpan / fromSpan).coerceIn(1f, MAX_ZOOM) / now
        zoom.postTranslate(lastX - fromX, lastY - fromY)
        zoom.postScale(by, by, lastX, lastY)
        // It always fills the view.
        val values = FloatArray(9).also(zoom::getValues)
        val scale = values[Matrix.MSCALE_X]
        zoom.postTranslate(
            values[Matrix.MTRANS_X].let { it.coerceIn(width * (1 - scale), 0f) - it },
            values[Matrix.MTRANS_Y].let { it.coerceIn(height * (1 - scale), 0f) - it }
        )
    }

    private companion object {
        const val MAX_ZOOM = 8f
    }
}
