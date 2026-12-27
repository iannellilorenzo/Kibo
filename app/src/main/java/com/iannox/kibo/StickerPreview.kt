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
 * The sticker [draft] will be. A finger moves the layer it is on, or else the picture under a frame; two of them
 * make it larger and turn it. It can also draw around what to keep.
 */
@SuppressLint("ViewConstructor")
internal class StickerPreview(
    context: Context,
    private val draft: StickerDraft,
    private val onPick: (layer: Int) -> Unit,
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

    /** What [picture] comes from, if it is a video. */
    var player: ClipPlayer? = null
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
    /** What the finger is drawing; null once it is lifted. */
    private var stroke: Stroke? = null
    /** What it draws on, until all the fingers are lifted. */
    private var sheet: StickerDrawing.Sheet? = null
    private var inkFinger = -1
    /** The layer the fingers move; -1 for the picture. */
    private var held = -1

    private var stickerWidth by draft::shownWidth
    private var stickerHeight by draft::shownHeight

    /** Square, but for what moves: that has the shape of what is kept of it. */
    private fun measureSticker(picture: Bitmap) {
        val (wide, tall) = if (draft.motion == null) 1 to 1 else draft.shown.size(picture.width, picture.height, 1000)
        val scale = minOf(width / wide.toFloat(), height / tall.toFloat())
        stickerWidth = wide * scale
        stickerHeight = tall * scale
    }

    override fun onDraw(canvas: Canvas) {
        val picture = picture ?: return
        val moment = momentNow()
        moving?.let { showMoment(it, picture, moment) }
        // Nothing else tells when the next moment of a still picture is.
        if (draft.motion?.isStill == true) postInvalidateDelayed(draft.clip.stepMs.toLong())
        measureSticker(picture)
        canvas.translate((width - stickerWidth) / 2, (height - stickerHeight) / 2)
        card.setBounds(0, 0, stickerWidth.toInt(), stickerHeight.toInt())
        card.draw(canvas)
        canvas.clipRect(0f, 0f, stickerWidth, stickerHeight)
        draft.shown.draw(canvas, stickerWidth, stickerHeight, picture, moment)
        if (draft.drawing) return canvas.drawPath(line, linePaint)
        val picked = draft.design.layers.getOrNull(draft.picked)
        if (picked == null || draft.inking) return
        if (moment != null && picked.timing.shownAt(moment) == 0f) {
            // Faint while it is not there, for a finger to find it.
            canvas.saveLayerAlpha(null, 70)
            picked.draw(canvas, stickerWidth, stickerHeight)
            canvas.restore()
        }
        picked.drawFrame(canvas, stickerWidth, stickerHeight, linePaint)
    }

    /** Where what is on show is, of all the sticker will last; null for a still one. */
    private fun momentNow(): StickerLayer.Moment? {
        val motion = draft.motion ?: return null
        val clip = draft.clip
        val count = clip.count(motion.durationMs.toLong())
        val steps = clip.steps(count)
        val player = player ?: return StickerLayer.Moment((SystemClock.uptimeMillis() / clip.stepMs % steps).toInt(), steps, clip.stepMs)
        // A video only plays forward: every other time stands for the way back.
        val before = if (clip.order == StickerClip.Order.BOTH_WAYS && player.laps % 2 == 1) count else 0
        return StickerLayer.Moment((before + player.playedMs / clip.stepMs).coerceAtMost(steps - 1), steps, clip.stepMs)
    }

    private fun showMoment(moving: MovingPicture, picture: Bitmap, moment: StickerLayer.Moment?) {
        val clip = draft.clip
        picture.eraseColor(0)
        val canvas = Canvas(picture).apply { scale(movingScale, movingScale) }
        moving.draw(canvas, if (moment == null || clip.keepsAll(moving.durationMs) && !draft.design.layersMove) {
            (SystemClock.uptimeMillis() % moving.durationMs.coerceAtLeast(1)).toInt()
        } else if (moving.goesBack) {
            val moments = moments?.takeIf { it.first == clip } ?: (clip to clip.moments(moving.durationMs)).also { moments = it }
            moments.second[moment.step]
        } else {
            clip.sourceMs(moment.step % clip.count(moving.durationMs.toLong()))
        })
        postInvalidateDelayed(minOf(clip.stepMs, StickerClip.STEP_MS).toLong())
    }

    // Nothing to click: what it does has no use without seeing it.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val picture = picture ?: return super.onTouchEvent(event)
        measureSticker(picture)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val draws = draft.drawing || draft.inking
            held = if (draws) -1 else layerUnder(event)
            if (!draws && held < 0 && draft.picked < 0 && draft.design.cut !is StickerCut.Frame) return super.onTouchEvent(event)
            // The page would scroll under it.
            parent.requestDisallowInterceptTouchEvent(true)
            if (held >= 0 && held != draft.picked) onPick(held)
        }
        when {
            // Another finger may have chosen to move the drawing: this one would make it jump.
            draft.inking || sheet != null -> ink(event)
            draft.drawing -> draw(event)
            else -> drag(event)
        }
        return true
    }

    private fun stickerX(viewX: Float) = viewX - (width - stickerWidth) / 2
    private fun stickerY(viewY: Float) = viewY - (height - stickerHeight) / 2

    private fun layerUnder(event: MotionEvent): Int {
        val slack = context.dp(10).toFloat()
        val moment = momentNow()
        // The ones added last are over the others.
        return draft.design.layers.withIndex().indexOfLast { (i, layer) ->
            (i == draft.picked || moment == null || layer.timing.shownAt(moment) > 0) &&
                layer.isUnder(stickerX(event.x), stickerY(event.y), stickerWidth, stickerHeight, slack)
        }
    }

    private fun drag(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                // A small one has no room for two fingers.
                if (held < 0) held = draft.picked
                lastAngle = angle(event)
                lastSpan = span(event)
                firstSpan = lastSpan
                firstSizePct = draft.design.layers.getOrNull(held)?.sizePct ?: 0
            }
            MotionEvent.ACTION_MOVE -> when {
                event.pointerCount == 1 -> move(event.x - lastX, event.y - lastY)
                event.pointerCount == 2 -> {
                    val angle = angle(event)
                    val span = span(event)
                    // From where it started: a whole size at a time, slow fingers would never change it.
                    if (held >= 0) draft.changeLayer(held) { turned(angle - lastAngle).resized(firstSizePct * span / firstSpan) }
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
                if (held >= 0) draft.changeLayer(held) { settled(stickerWidth, stickerHeight) }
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
        if (held >= 0) draft.changeLayer(held) { moved(dx, dy, stickerWidth, stickerHeight) } else movePicture(dx, dy, 1f)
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

    private fun ink(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val layer = draft.design.layers.getOrNull(draft.picked) ?: return
                val drawing = layer.content as? StickerDrawing ?: return
                held = draft.picked
                val sheet = StickerDrawing.Sheet(layer, stickerWidth, stickerHeight)
                this.sheet = sheet
                val width = context.dp(KiboPrefs.INK_WIDTH_DP.get(context)) / sheet.scale
                val started = Stroke(KiboPrefs.INK_COLOR.get(context), width, Brush.entries[KiboPrefs.INK_BRUSH.get(context)])
                // The palm, or another finger, leaves no line.
                inkFinger = event.getPointerId(0)
                stroke = started
                addInk(event.x, event.y)
                draft.changeLayer(held) { copy(content = drawing.copy(strokes = drawing.strokes + started)) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!draft.inking) endStroke()
                val i = event.findPointerIndex(inkFinger)
                if (i == -1) return
                for (h in 0 until event.historySize) addInk(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                addInk(event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == inkFinger) endStroke()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                endStroke()
                sheet = null
            }
        }
        invalidate()
    }

    private fun addInk(viewX: Float, viewY: Float) {
        stroke?.let { sheet?.add(it, stickerX(viewX), stickerY(viewY)) }
    }

    private fun endStroke() {
        val ended = stroke ?: return
        stroke = null
        draft.changeLayer(held) {
            // Another finger may have undone it, or changed the layers, before this one was lifted.
            val strokes = (content as? StickerDrawing)?.strokes.orEmpty()
            if (ended in strokes) StickerDrawing.Sheet(this, stickerWidth, stickerHeight).holding(strokes) else this
        }
        onSettled()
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
