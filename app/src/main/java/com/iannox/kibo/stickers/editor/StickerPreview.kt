package com.iannox.kibo.stickers.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerCut

/**
 * The sticker [draft] will be. The fingers move what is on it ([PlaceGesture]), bend a text ([TextBender]), draw and
 * rub ([InkGesture]), or go around what to keep ([OutlineGesture]).
 */
@SuppressLint("ViewConstructor")
internal class StickerPreview(
    context: Context,
    private val draft: StickerDraft,
    private val onPick: (layer: Int) -> Unit,
    /** Once the finger that changed [draft] is lifted. */
    private val onSettled: () -> Unit
) : View(context) {
    private val moment = ShownMoment(draft)
    private val place = StickerPlace(this, draft)
    private val bender = TextBender(context, draft, place)
    private val mover = PlaceGesture(context, draft, place, moment)
    private val ink = InkGesture(context, draft, place, onSettled)
    private val outline = OutlineGesture(draft, place)
    private val drawing = PreviewDrawing(context, draft, place, bender)

    /** The one on show, of the many of what moves. */
    var picture: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /** What [picture] is taken from, if it goes by itself. */
    var moving: MovingPicture?
        get() = moment.moving
        set(value) {
            picture = moment.start(value)
        }

    /** What [picture] comes from, if it is a video. */
    var player by moment::player

    /** What goes by itself starts again. */
    fun restart() {
        moment.restart()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val picture = picture ?: return
        val now = moment.now()
        moment.drawOn(picture, now)?.let(::postInvalidateDelayed)
        // Nothing else tells when the next moment of a still picture is.
        if (draft.motion?.isStill == true) postInvalidateDelayed(draft.clip.stepMs.toLong())
        place.measure(picture)
        drawing.draw(canvas, picture, now, outline.line, ink.rubbed)
    }

    // Nothing to click: what it does has no use without seeing it.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val picture = picture ?: return super.onTouchEvent(event)
        place.measure(picture)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!start(event, picture)) return super.onTouchEvent(event)
            // The page would scroll under it.
            parent.requestDisallowInterceptTouchEvent(true)
        }
        if (bender.isBending) {
            if (bender.onTouch(event)) onSettled()
            return true
        }
        // Another finger may have chosen to move the drawing: this one would make it jump.
        if (draft.inking || draft.rubbing || ink.isUnderWay) {
            ink.onTouch(event, picture)
        } else if (draft.drawing) {
            if (outline.onTouch(event, picture)) onSettled()
        } else {
            if (mover.onTouch(event, picture)) onSettled()
            return true
        }
        mover.follow(event)
        invalidate()
        return true
    }

    /** What the finger that comes down is for; false for nothing here. */
    private fun start(event: MotionEvent, picture: Bitmap): Boolean {
        if (draft.arranging) {
            val cell = cellUnder(event, picture)
            if (cell < 0) return false
            draft.touchCell(cell)
        }
        if (bender.start(event)) return true
        val movesLayers = !draft.drawing && !draft.rubbing && !draft.inking && !draft.arranging
        val layer = if (movesLayers) mover.layerUnder(event) else -1
        if (movesLayers && layer < 0 && draft.picked < 0 && draft.design.cut !is StickerCut.Frame) return false
        mover.start(layer)
        if (layer >= 0 && layer != draft.picked) onPick(layer)
        // Of its two ends, the one already chosen if they are both there.
        else if (layer >= 0 && !mover.isAt(event, draft.arriving) && mover.isAt(event, !draft.arriving)) draft.arriving = !draft.arriving
        return true
    }

    /** The picture of a collage a finger is on; -1 for none. */
    private fun cellUnder(event: MotionEvent, picture: Bitmap): Int {
        val collage = draft.collage ?: return -1
        // The one being changed has the place to itself.
        if (collage.inTurn) return if (draft.cell >= 0) draft.cell else collage.sceneAt(moment.ms)
        val scale = draft.shown.scale(place.width, place.height, picture)
        return collage.cellAt(
            (place.x(event.x) - place.width / 2) / scale + picture.width / 2, (place.y(event.y) - place.height / 2) / scale + picture.height / 2
        )
    }
}
