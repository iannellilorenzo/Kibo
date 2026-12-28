package com.iannox.kibo.stickers.editor

import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import com.iannox.kibo.stickers.design.StickerCut
import com.iannox.kibo.ui.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/** A finger moves the layer it is on, or else the picture under a frame; two of them make it larger and turn it. */
internal class PlaceGesture(
    private val context: Context,
    private val draft: StickerDraft,
    private val place: StickerPlace,
    private val moment: ShownMoment
) {
    /** The layer the fingers move; -1 for the picture. */
    private var held = -1
    private val finger = FirstFinger()
    private var lastAngle = 0f
    // Android's own detector ignores fingers closer than an inch, which is half of this view.
    private var lastSpan = 1f
    private var firstSpan = 1f
    private var firstSizePct = 0

    fun start(layer: Int) {
        held = layer
    }

    /** While the fingers do something else, for the next they do not to jump. */
    fun follow(event: MotionEvent) = finger.follow(event)

    fun layerUnder(event: MotionEvent): Int {
        val now = moment.now()
        val layers = draft.design.layers
        val isOnPicked = isAt(event, arrival = false) || isAt(event, arrival = true)
        // Both ends of its way are on show over the others.
        if (isOnPicked && now != null && layers[draft.picked].travel != null) return draft.picked
        // The ones added last are over the others.
        return layers.withIndex().indexOfLast { (i, layer) ->
            if (i == draft.picked) isOnPicked
            else (now == null || layer.timing.shownAt(now) > 0) && layer.isUnder(
                place.x(event.x), place.y(event.y), place.width, place.height, context.dp(SLACK_DP).toFloat(),
                if (now == null) layer.center(place.width, place.height) else layer.centerAt(place.width, place.height, layer.timing.passedAt(now))
            )
        }
    }

    /** Whether a finger is on the layer picked, where it starts from or where it arrives. */
    fun isAt(event: MotionEvent, arrival: Boolean): Boolean {
        val layer = draft.design.layers.getOrNull(draft.picked) ?: return false
        val middle = if (arrival && draft.motion != null) layer.arrival(place.width, place.height) else layer.center(place.width, place.height)
        return layer.isUnder(place.x(event.x), place.y(event.y), place.width, place.height, context.dp(SLACK_DP).toFloat(), middle)
    }

    /** True once the fingers are lifted. */
    fun onTouch(event: MotionEvent, picture: Bitmap): Boolean {
        val action = event.actionMasked
        if (event.pointerCount == 2 && action == MotionEvent.ACTION_POINTER_DOWN) startTurning(event)
        if (action == MotionEvent.ACTION_MOVE) {
            if (event.pointerCount == 1) move(event.x - finger.x, event.y - finger.y, picture)
            if (event.pointerCount == 2) turn(event, picture)
        }
        finger.follow(event)
        val isLifted = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (isLifted && held >= 0) draft.changePlace(held) { settled(place.width, place.height) }
        return isLifted
    }

    private fun startTurning(event: MotionEvent) {
        // A small one has no room for two fingers.
        if (held < 0) held = draft.picked
        lastAngle = angle(event)
        lastSpan = span(event)
        firstSpan = lastSpan
        firstSizePct = draft.design.layers.getOrNull(held)?.sizePct ?: 0
    }

    private fun turn(event: MotionEvent, picture: Bitmap) {
        val angle = angle(event)
        val span = span(event)
        // From where it started: a whole size at a time, slow fingers would never change it.
        if (held >= 0) draft.changePlace(held) { turned(angle - lastAngle).resized(firstSizePct * span / firstSpan) }
        else movePicture(0f, 0f, span / lastSpan, picture)
        lastAngle = angle
        lastSpan = span
    }

    private fun angle(event: MotionEvent) =
        atan2(event.getY(1) - event.getY(0), event.getX(1) - event.getX(0)) * 180 / PI.toFloat()

    private fun span(event: MotionEvent) = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(1f)

    private fun move(dx: Float, dy: Float, picture: Bitmap) {
        if (held >= 0) draft.changePlace(held) { moved(dx, dy, place.width, place.height) } else movePicture(dx, dy, 1f, picture)
    }

    private fun movePicture(dx: Float, dy: Float, scale: Float, picture: Bitmap) {
        if (draft.arranging) {
            val shown = draft.shown.scale(place.width, place.height, picture)
            draft.collage = draft.collage?.moved(draft.cell, dx / shown, dy / shown, scale)
            return
        }
        val design = draft.design
        val frame = design.cut as? StickerCut.Frame ?: return
        val wide = design.turn.width(picture.width, picture.height)
        val tall = design.turn.height(picture.width, picture.height)
        val shown = design.scale(place.width, place.height, picture) * frame.area(wide, tall).width
        draft.design = design.copy(cut = frame.moved(dx / shown, dy / shown, scale, wide, tall))
    }

    private companion object {
        /** How far from a layer a finger may be. */
        const val SLACK_DP = 10
    }
}
