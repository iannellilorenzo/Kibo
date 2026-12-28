package com.iannox.kibo.stickers.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.SampleBuffer
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.Hues
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerCut
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.stickers.design.TextBend
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.uiColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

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
            drawn = null
            moments = null
            movingScale = if (value == null) 1f else minOf(1f, MAX_MOVING_PX / maxOf(value.width, value.height))
            picture = value?.let {
                Bitmap.createBitmap((it.width * movingScale).toInt().coerceAtLeast(1), (it.height * movingScale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            }
        }
    private var movingScale = 1f
    /** What [picture] has, of a collage. */
    private var drawn: Collage? = null
    /** The moment of [moving] on show. */
    private var shownMs = 0

    /** What [picture] comes from, if it is a video. */
    var player: ClipPlayer? = null
    private var moments: Pair<StickerClip, List<Int>>? = null

    private val card = context.roundedBox(context.uiColor(R.color.key_action_bg), 12)
    private val line = Path()
    /** Apart from [line], which is on show before a finger draws. */
    private val way = Path()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = context.dp(3).toFloat()
        color = context.uiColor(R.color.key_enter_bg)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.uiColor(R.color.key_enter_text) }
    /** How much the text picked is, while a finger bends it; null while none does. */
    private var bent: Float? = null
    private val dots = DashPathEffect(floatArrayOf(1f, context.dp(8).toFloat()), 0f)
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
    /** From the view to the units of a [StickerMask], while a finger rubs. */
    private var rubSheet: Matrix? = null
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
        if (draft.rubbing) return drawRubbed(canvas, picture)
        draft.shown.draw(canvas, stickerWidth, stickerHeight, picture, moment)
        if (draft.drawing) return canvas.drawPath(line, linePaint)
        if (draft.arranging) return drawCell(canvas, picture)
        val picked = draft.design.layers.getOrNull(draft.picked)
        if (picked == null || draft.inking) return
        if (moment != null && picked.travel != null) drawTravel(canvas, picked)
        else {
            if (moment != null && picked.timing.shownAt(moment) == 0f) drawFaint(canvas, picked)
            picked.drawFrame(canvas, stickerWidth, stickerHeight, linePaint)
        }
        drawHandle(canvas, picked)
    }

    /** With what was taken away still there to be found, and a glass over what is under the finger. */
    private fun drawRubbed(canvas: Canvas, picture: Bitmap) {
        val design = draft.shown
        fun drawAll() {
            canvas.saveLayerAlpha(null, 60)
            design.copy(mask = StickerMask()).draw(canvas, stickerWidth, stickerHeight, picture)
            canvas.restore()
            design.draw(canvas, stickerWidth, stickerHeight, picture)
        }
        drawAll()
        if (rubSheet == null) return
        val x = stickerX(lastX)
        val y = stickerY(lastY)
        val reach = context.dp(MakerSettings.RUB_WIDTH_DP.get(context)) / 2f
        linePaint.strokeWidth = context.dp(1).toFloat()
        canvas.drawCircle(x, y, reach, linePaint)
        if (MakerSettings.RUB_GLASS.get(context)) {
            val radius = minOf(context.dp(56).toFloat(), stickerWidth / 4, stickerHeight / 4)
            val edge = radius + context.dp(6)
            // In the corner the finger is not in.
            val glassX = if (x < stickerWidth / 2 && y < stickerHeight / 2) stickerWidth - edge else edge
            canvas.save()
            canvas.clipPath(Path().apply { addCircle(glassX, edge, radius, Path.Direction.CW) })
            canvas.drawColor(context.uiColor(R.color.key_action_bg))
            canvas.translate(glassX, edge)
            canvas.scale(GLASS, GLASS)
            canvas.translate(-x, -y)
            drawAll()
            linePaint.strokeWidth /= GLASS
            canvas.drawCircle(x, y, reach, linePaint)
            canvas.restore()
            linePaint.strokeWidth = context.dp(3).toFloat()
            canvas.drawCircle(glassX, edge, radius, linePaint)
        }
        linePaint.strokeWidth = context.dp(3).toFloat()
    }

    /** What a finger bends a text by; null for what has no curve. */
    private fun handleOf(layer: StickerLayer): Pair<Float, Float>? {
        val curve = (layer.content as? StickerText)?.curve
        if (curve == null || curve == TextBend.Curve.NONE) return null
        return layer.handle(stickerWidth, stickerHeight, middleOf(layer))
    }

    private fun middleOf(layer: StickerLayer) =
        if (draft.arriving && draft.motion != null) layer.arrival(stickerWidth, stickerHeight) else layer.center(stickerWidth, stickerHeight)

    private fun isOnHandle(event: MotionEvent, layer: StickerLayer): Boolean {
        val (x, y) = handleOf(layer) ?: return false
        val (middleX, middleY) = middleOf(layer)
        // A small text has to be left some room to be dragged by.
        val reach = (hypot(x - middleX, y - middleY) / 2).coerceIn(context.dp(12).toFloat(), context.dp(24).toFloat())
        return hypot(stickerX(event.x) - x, stickerY(event.y) - y) < reach
    }

    private fun drawHandle(canvas: Canvas, layer: StickerLayer) {
        val (x, y) = handleOf(layer) ?: return
        val radius = context.dp(9).toFloat()
        canvas.drawCircle(x, y, radius, handlePaint)
        canvas.drawCircle(x, y, radius, linePaint)
    }

    /** A line around the picture of a collage being changed. */
    private fun drawCell(canvas: Canvas, picture: Bitmap) {
        val place = draft.collage?.places?.getOrNull(draft.cell) ?: return
        val scale = draft.shown.scale(stickerWidth, stickerHeight, picture)
        val left = stickerWidth / 2 + (place.left - picture.width / 2) * scale
        val top = stickerHeight / 2 + (place.top - picture.height / 2) * scale
        canvas.drawRect(left, top, left + place.width * scale, top + place.height * scale, linePaint)
    }

    /** The picture of a collage a finger is on; -1 for none. */
    private fun cellUnder(event: MotionEvent, picture: Bitmap): Int {
        // The one being changed has the place to itself.
        draft.collage?.let { if (it.inTurn) return if (draft.cell >= 0) draft.cell else it.sceneAt(shownMs) }
        val scale = draft.shown.scale(stickerWidth, stickerHeight, picture)
        return draft.collage?.cellAt(
            (stickerX(event.x) - stickerWidth / 2) / scale + picture.width / 2, (stickerY(event.y) - stickerHeight / 2) / scale + picture.height / 2
        ) ?: -1
    }

    /** Where it is not at the moment, for a finger to find it. */
    private fun drawFaint(canvas: Canvas, layer: StickerLayer) {
        canvas.saveLayerAlpha(null, 70)
        layer.draw(canvas, stickerWidth, stickerHeight)
        canvas.restore()
    }

    /** The way [layer] goes, and both its ends: a finger moves the one with the frame. */
    private fun drawTravel(canvas: Canvas, layer: StickerLayer) {
        way.rewind()
        for (i in 0..WAY_POINTS) {
            val (x, y) = layer.centerAt(stickerWidth, stickerHeight, i / WAY_POINTS.toFloat())
            if (i == 0) way.moveTo(x, y) else way.lineTo(x, y)
        }
        linePaint.pathEffect = dots
        canvas.drawPath(way, linePaint)
        linePaint.pathEffect = null
        val (startX, startY) = layer.center(stickerWidth, stickerHeight)
        val (endX, endY) = layer.arrival(stickerWidth, stickerHeight)
        for (arrival in listOf(false, true)) {
            canvas.save()
            if (arrival) canvas.translate(endX - startX, endY - startY)
            drawFaint(canvas, layer)
            if (arrival == draft.arriving) layer.drawFrame(canvas, stickerWidth, stickerHeight, linePaint)
            canvas.restore()
        }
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
        // A collage that does not move is drawn again only as it changes.
        if (moving.durationMs == 0 && drawn === draft.collage) return
        drawn = draft.collage
        picture.eraseColor(0)
        val canvas = Canvas(picture).apply { scale(movingScale, movingScale) }
        if (moving.durationMs == 0) return moving.draw(canvas, 0)
        shownMs = if (moment == null || clip.keepsAll(moving.durationMs) && !draft.design.overMoves) {
            (SystemClock.uptimeMillis() % moving.durationMs.coerceAtLeast(1)).toInt()
        } else if (moving.goesBack) {
            val moments = moments?.takeIf { it.first == clip } ?: (clip to clip.moments(moving.durationMs)).also { moments = it }
            moments.second[moment.step]
        } else {
            clip.sourceMs(moment.step % clip.count(moving.durationMs.toLong()))
        }
        moving.draw(canvas, shownMs)
        postInvalidateDelayed(minOf(clip.stepMs, StickerClip.STEP_MS).toLong())
    }

    // Nothing to click: what it does has no use without seeing it.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val picture = picture ?: return super.onTouchEvent(event)
        measureSticker(picture)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (draft.arranging) {
                val cell = cellUnder(event, picture)
                if (cell < 0) return super.onTouchEvent(event)
                draft.touchCell(cell)
            }
            val picked = draft.design.layers.getOrNull(draft.picked)?.takeIf { !draft.inking }
            if (picked != null && isOnHandle(event, picked)) {
                val text = picked.content as StickerText
                bent = if (text.curve == TextBend.Curve.RING) abs(text.bendPct).toFloat() else text.bendPct.toFloat()
                lastX = event.x
                lastY = event.y
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }
            val draws = draft.drawing || draft.rubbing || draft.inking || draft.arranging
            held = if (draws) -1 else layerUnder(event)
            if (!draws && held < 0 && draft.picked < 0 && draft.design.cut !is StickerCut.Frame) return super.onTouchEvent(event)
            // The page would scroll under it.
            parent.requestDisallowInterceptTouchEvent(true)
            if (held >= 0 && held != draft.picked) onPick(held)
            // Of its two ends, the one already chosen if they are both there.
            else if (held >= 0 && !isAt(event, draft.arriving) && isAt(event, !draft.arriving)) draft.arriving = !draft.arriving
        }
        if (bent != null) {
            bend(event)
            return true
        }
        when {
            // Another finger may have chosen to move the drawing: this one would make it jump.
            draft.inking || draft.rubbing || sheet != null || rubSheet != null -> ink(event)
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
        val layers = draft.design.layers
        val isOnPicked = isAt(event, arrival = false) || isAt(event, arrival = true)
        // Both ends of its way are on show over the others.
        if (isOnPicked && moment != null && layers[draft.picked].travel != null) return draft.picked
        // The ones added last are over the others.
        return layers.withIndex().indexOfLast { (i, layer) ->
            if (i == draft.picked) isOnPicked
            else (moment == null || layer.timing.shownAt(moment) > 0) && layer.isUnder(
                stickerX(event.x), stickerY(event.y), stickerWidth, stickerHeight, slack,
                if (moment == null) layer.center(stickerWidth, stickerHeight) else layer.centerAt(stickerWidth, stickerHeight, layer.timing.passedAt(moment))
            )
        }
    }

    /** Whether a finger is on the layer picked, where it starts from or where it arrives. */
    private fun isAt(event: MotionEvent, arrival: Boolean): Boolean {
        val layer = draft.design.layers.getOrNull(draft.picked) ?: return false
        val place = if (arrival && draft.motion != null) layer.arrival(stickerWidth, stickerHeight) else layer.center(stickerWidth, stickerHeight)
        return layer.isUnder(stickerX(event.x), stickerY(event.y), stickerWidth, stickerHeight, context.dp(10).toFloat(), place)
    }

    /** Up bends it up, as the text itself has it if it is turned. */
    private fun bend(event: MotionEvent) {
        val layer = draft.design.layers.getOrNull(draft.picked)
        if (layer != null && event.actionMasked == MotionEvent.ACTION_MOVE) {
            val turned = layer.angle * PI.toFloat() / 180
            val up = (event.x - lastX) * sin(turned) - (event.y - lastY) * cos(turned)
            val now = (bent!! + up / stickerHeight * 200).coerceIn(-100f, 100f)
            bent = now
            draft.changeLayer(draft.picked) { copy(content = (content as? StickerText)?.bent(now) ?: content) }
        } else if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            bent = null
            onSettled()
        }
        // The finger that stays is not where the other one was.
        val finger = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == 0) 1 else 0
        lastX = event.getX(finger)
        lastY = event.getY(finger)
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
                    if (held >= 0) draft.changePlace(held) { turned(angle - lastAngle).resized(firstSizePct * span / firstSpan) }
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
                if (held >= 0) draft.changePlace(held) { settled(stickerWidth, stickerHeight) }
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
        if (held >= 0) draft.changePlace(held) { moved(dx, dy, stickerWidth, stickerHeight) } else movePicture(dx, dy, 1f)
    }

    private fun movePicture(dx: Float, dy: Float, scale: Float) {
        val picture = picture ?: return
        if (draft.arranging) {
            val shown = draft.shown.scale(stickerWidth, stickerHeight, picture)
            draft.collage = draft.collage?.moved(draft.cell, dx / shown, dy / shown, scale)
            return
        }
        val design = draft.design
        val frame = design.cut as? StickerCut.Frame ?: return
        val wide = design.turn.width(picture.width, picture.height)
        val tall = design.turn.height(picture.width, picture.height)
        val shown = design.scale(stickerWidth, stickerHeight, picture) * frame.area(wide, tall).width
        draft.design = design.copy(cut = frame.moved(dx / shown, dy / shown, scale, wide, tall))
    }

    private fun ink(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (draft.rubbing) {
                startRub(event)
            } else {
                val layer = draft.design.layers.getOrNull(draft.picked) ?: return
                val drawing = layer.content as? StickerDrawing ?: return
                held = draft.picked
                val sheet = StickerDrawing.Sheet(layer, stickerWidth, stickerHeight)
                this.sheet = sheet
                val width = context.dp(MakerSettings.INK_WIDTH_DP.get(context)) / sheet.scale
                val tip = Stroke.Tip(MakerSettings.INK_GAP_PCT.get(context), Hues.entries[MakerSettings.INK_HUES.get(context)], MakerSettings.getInkEmoji(context))
                val started = Stroke(MakerSettings.INK_COLOR.get(context), width, Brush.entries[MakerSettings.INK_BRUSH.get(context)], tip)
                // The palm, or another finger, leaves no line.
                inkFinger = event.getPointerId(0)
                stroke = started
                addInk(event.x, event.y)
                draft.changeLayer(held) { copy(content = drawing.copy(strokes = drawing.strokes + started)) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!draft.inking && !draft.rubbing) endStroke()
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

    private fun startRub(event: MotionEvent) {
        val picture = picture ?: return
        val units = 1000f / maxOf(picture.width, picture.height)
        val sheet = Matrix()
        if (!draft.shown.placement(stickerWidth, stickerHeight, picture).invert(sheet)) return
        sheet.preTranslate(-(width - stickerWidth) / 2, -(height - stickerHeight) / 2)
        sheet.postScale(units, units)
        rubSheet = sheet
        inkFinger = event.getPointerId(0)
        val started = Stroke(0, sheet.mapRadius(context.dp(MakerSettings.RUB_WIDTH_DP.get(context)).toFloat()))
        stroke = started
        addInk(event.x, event.y)
        val rub = StickerMask.Rub(started, draft.restoring, MakerSettings.RUB_SOFT_PCT.get(context))
        draft.design = draft.design.run { copy(mask = mask + rub) }
    }

    private fun addInk(viewX: Float, viewY: Float) {
        rubSheet?.let {
            lastX = viewX
            lastY = viewY
            val point = floatArrayOf(viewX, viewY).also(it::mapPoints)
            stroke?.add(point[0], point[1])
            return
        }
        stroke?.let { sheet?.add(it, stickerX(viewX), stickerY(viewY)) }
    }

    private fun endStroke() {
        val ended = stroke ?: return
        stroke = null
        if (rubSheet != null) {
            rubSheet = null
            return onSettled()
        }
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
        const val WAY_POINTS = 120
        /** How many times larger what is under the finger is seen. */
        const val GLASS = 2.5f
    }
}
