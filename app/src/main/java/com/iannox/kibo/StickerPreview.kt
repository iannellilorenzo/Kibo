package com.iannox.kibo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The sticker [draft] will be. A finger moves the text it is on, or else the picture under a frame; two of them
 * make it larger and turn it. It can also draw around what to keep.
 */
@SuppressLint("ViewConstructor")
internal class StickerPreview(
    context: Context,
    private val draft: StickerDraft,
    private val onPick: (text: Int) -> Unit,
    /** Once the finger that changed [draft] is lifted. */
    private val onSettled: () -> Unit
) : View(context) {
    /** The one on show, of the many of what moves. */
    var picture: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /** What [picture] is taken from, if it goes by itself. */
    var moving: MovingPicture? = null
        set(value) {
            field = value
            movingScale = if (value == null) 1f else minOf(1f, MAX_MOVING_PX / maxOf(value.width, value.height))
            picture = value?.let {
                Bitmap.createBitmap((it.width * movingScale).toInt().coerceAtLeast(1), (it.height * movingScale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            }
        }
    private var movingScale = 1f
    private var moments: Pair<StickerClip, List<Int>>? = null

    private val card = context.roundedBox(context.uiColor(R.color.key_action_bg), 12)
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
    private var lastAngle = 0f
    // Android's own detector ignores fingers closer than an inch, which is half of this view.
    private var lastSpan = 1f
    private var firstSpan = 1f
    private var firstSizePct = 0
    /** The text the fingers move; -1 for the picture. */
    private var held = -1

    private var stickerWidth = 0f
    private var stickerHeight = 0f

    /** Square, but for what moves: that has the shape of what is kept of it. */
    private fun measureSticker(picture: Bitmap) {
        val (wide, tall) = if (draft.motion == null) 1 to 1 else draft.shown.size(picture.width, picture.height, 1000)
        val scale = minOf(width / wide.toFloat(), height / tall.toFloat())
        stickerWidth = wide * scale
        stickerHeight = tall * scale
    }

    override fun onDraw(canvas: Canvas) {
        val picture = picture ?: return
        moving?.let { showMoment(it, picture) }
        measureSticker(picture)
        canvas.translate((width - stickerWidth) / 2, (height - stickerHeight) / 2)
        card.setBounds(0, 0, stickerWidth.toInt(), stickerHeight.toInt())
        card.draw(canvas)
        canvas.clipRect(0f, 0f, stickerWidth, stickerHeight)
        draft.shown.draw(canvas, stickerWidth, stickerHeight, picture)
        if (draft.drawing) canvas.drawPath(line, linePaint)
        else draft.design.texts.getOrNull(draft.picked)?.drawFrame(canvas, stickerWidth, stickerHeight, linePaint)
    }

    private fun showMoment(moving: MovingPicture, picture: Bitmap) {
        val clip = draft.clip
        val now = SystemClock.uptimeMillis()
        picture.eraseColor(0)
        val canvas = Canvas(picture).apply { scale(movingScale, movingScale) }
        moving.draw(canvas, if (clip.keepsAll(moving.durationMs)) {
            (now % moving.durationMs.coerceAtLeast(1)).toInt()
        } else {
            val moments = moments?.takeIf { it.first == clip } ?: (clip to (if (moving.goesBack) clip else clip.copy(order = StickerClip.Order.FORWARD)).moments(moving.durationMs)).also { moments = it }
            moments.second[(now / clip.stepMs % moments.second.size).toInt()]
        })
        postInvalidateDelayed(minOf(clip.stepMs, StickerClip.STEP_MS).toLong())
    }

    // Nothing to click: what it does has no use without seeing it.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val picture = picture ?: return super.onTouchEvent(event)
        measureSticker(picture)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            held = if (draft.drawing) -1 else textUnder(event)
            if (!draft.drawing && held < 0 && draft.picked < 0 && draft.design.cut !is StickerCut.Frame) return super.onTouchEvent(event)
            // The page would scroll under it.
            parent.requestDisallowInterceptTouchEvent(true)
            if (held >= 0 && held != draft.picked) onPick(held)
        }
        if (draft.drawing) draw(event) else drag(event)
        return true
    }

    private fun stickerX(viewX: Float) = viewX - (width - stickerWidth) / 2
    private fun stickerY(viewY: Float) = viewY - (height - stickerHeight) / 2

    private fun textUnder(event: MotionEvent): Int {
        val slack = context.dp(10).toFloat()
        // The ones added last are over the others.
        return draft.design.texts.indexOfLast { it.isUnder(stickerX(event.x), stickerY(event.y), stickerWidth, stickerHeight, slack) }
    }

    private fun drag(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                // A small text has no room for two fingers.
                if (held < 0) held = draft.picked
                lastAngle = angle(event)
                lastSpan = span(event)
                firstSpan = lastSpan
                firstSizePct = draft.design.texts.getOrNull(held)?.sizePct ?: 0
            }
            MotionEvent.ACTION_MOVE -> when {
                event.pointerCount == 1 -> move(event.x - lastX, event.y - lastY)
                event.pointerCount == 2 -> {
                    val angle = angle(event)
                    val span = span(event)
                    // From where it started: a whole size at a time, slow fingers would never change it.
                    if (held >= 0) draft.changeText(held) { turned(angle - lastAngle).resized(firstSizePct * span / firstSpan) }
                    else movePicture(0f, 0f, span / lastSpan)
                    lastAngle = angle
                    lastSpan = span
                }
            }
        }
        when (event.actionMasked) {
            // The finger that stays is not where the other one was.
            MotionEvent.ACTION_POINTER_UP -> {
                val left = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(left)
                lastY = event.getY(left)
                return
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (held >= 0) draft.changeText(held) { settled(stickerWidth, stickerHeight) }
                onSettled()
            }
        }
        lastX = event.x
        lastY = event.y
    }

    private fun angle(event: MotionEvent) =
        atan2(event.getY(1) - event.getY(0), event.getX(1) - event.getX(0)) * 180 / PI.toFloat()

    private fun span(event: MotionEvent) = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(1f)

    private fun move(dx: Float, dy: Float) {
        if (held >= 0) draft.changeText(held) { moved(dx, dy, stickerWidth, stickerHeight) } else movePicture(dx, dy, 1f)
    }

    private fun movePicture(dx: Float, dy: Float, scale: Float) {
        val picture = picture ?: return
        val design = draft.design
        val frame = design.cut as? StickerCut.Frame ?: return
        val wide = design.turn.width(picture.width, picture.height)
        val tall = design.turn.height(picture.width, picture.height)
        val shown = design.scale(stickerWidth, stickerHeight, picture) * frame.area(wide, tall).width
        draft.design = design.copy(cut = frame.moved(dx / shown, dy / shown, scale, wide, tall))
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
                if (outline != null) {
                    draft.design = draft.design.copy(cut = outline)
                    draft.drawing = false
                    onSettled()
                }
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
        val x = stickerX(viewX)
        val y = stickerY(viewY)
        if (xs.size == 0) line.moveTo(x, y) else line.lineTo(x, y)
        xs.add(x)
        ys.add(y)
    }

    private fun outline(): StickerCut.Outline? {
        val picture = picture ?: return null
        val shown = draft.shown
        val scale = shown.scale(stickerWidth, stickerHeight, picture)
        val wide = shown.turn.width(picture.width, picture.height) * scale
        val tall = shown.turn.height(picture.width, picture.height) * scale
        return StickerCut.Outline.of(
            FloatArray(xs.size) { (xs[it] - stickerWidth / 2) / wide + 0.5f },
            FloatArray(ys.size) { (ys[it] - stickerHeight / 2) / tall + 0.5f }
        )
    }

    private companion object {
        const val MAX_MOVING_PX = 1024f
    }
}
