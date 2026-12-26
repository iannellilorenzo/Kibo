package com.iannox.kibo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View

/** The sticker as it will be. A finger on it moves the picture under a frame, or draws around what to keep. */
@SuppressLint("ViewConstructor")
internal class StickerPreview(context: Context, private val onCut: (StickerCut) -> Unit) : View(context) {
    var picture: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }
    var design = StickerDesign()
        set(value) {
            field = value
            invalidate()
        }

    /** Whether a finger draws the outline: the whole picture is then on show. */
    var drawing = false
        set(value) {
            field = value
            invalidate()
        }

    // Not as light as the border may be.
    private val card = context.roundedBox(context.uiColor(R.color.key_action_bg), 20)
    private val line = Path()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = context.dp(3).toFloat()
        color = context.uiColor(R.color.key_enter_bg)
    }
    private val xs = SampleBuffer(256)
    private val ys = SampleBuffer(256)
    private var lastX = 0f
    private var lastY = 0f
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            move(0f, 0f, detector.scaleFactor)
            return true
        }
    })

    private val side get() = minOf(width, height).toFloat()

    override fun onDraw(canvas: Canvas) {
        val side = side
        canvas.translate((width - side) / 2, (height - side) / 2)
        card.setBounds(0, 0, side.toInt(), side.toInt())
        card.draw(canvas)
        val picture = picture ?: return
        design.draw(canvas, side, picture)
        if (drawing) canvas.drawPath(line, linePaint)
    }

    // Nothing to click: what it does has no use without seeing it.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val frame = design.cut as? StickerCut.Frame
        if (picture == null || !drawing && frame == null) return super.onTouchEvent(event)
        // The page would scroll under it.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (drawing) draw(event) else drag(event)
        return true
    }

    private fun drag(event: MotionEvent) {
        pinch.onTouchEvent(event)
        when (event.actionMasked) {
            // Dragging after a double tap zooms with one finger.
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1 && !pinch.isInProgress) move(event.x - lastX, event.y - lastY, 1f)
            // The finger that stays is not where the other one was.
            MotionEvent.ACTION_POINTER_UP -> {
                val left = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(left)
                lastY = event.getY(left)
                return
            }
        }
        lastX = event.x
        lastY = event.y
    }

    private fun move(dx: Float, dy: Float, scale: Float) {
        val picture = picture ?: return
        val frame = design.cut as? StickerCut.Frame ?: return
        val shown = design.cutSide(side)
        onCut(frame.moved(dx / shown, dy / shown, scale, picture.width, picture.height))
    }

    private fun draw(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                clearLine()
                addPoint(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until event.historySize) addPoint(event.getHistoricalX(h), event.getHistoricalY(h))
                addPoint(event.x, event.y)
            }
            // With another finger still down, the line would jump to it.
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (event.actionIndex == 0) {
                val outline = outline()
                clearLine()
                if (outline != null) onCut(outline)
            }
            MotionEvent.ACTION_CANCEL -> clearLine()
        }
        invalidate()
    }

    private fun clearLine() {
        xs.clear()
        ys.clear()
        line.rewind()
    }

    private fun addPoint(viewX: Float, viewY: Float) {
        val x = viewX - (width - side) / 2
        val y = viewY - (height - side) / 2
        if (xs.size == 0) line.moveTo(x, y) else line.lineTo(x, y)
        xs.add(x)
        ys.add(y)
    }

    private fun outline(): StickerCut.Outline? {
        val picture = picture ?: return null
        val shown = StickerCut.Whole.area(picture.width, picture.height)
        val scale = side / shown.side
        return StickerCut.Outline.of(
            FloatArray(xs.size) { ((xs[it] - side / 2) / scale + shown.centerX) / picture.width },
            FloatArray(ys.size) { ((ys[it] - side / 2) / scale + shown.centerY) / picture.height }
        )
    }
}
