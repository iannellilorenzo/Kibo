package com.iannox.kibo.stickers.editor

import android.content.Context
import android.view.MotionEvent
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.TextBend
import com.iannox.kibo.ui.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The handle a finger bends the text picked by. */
internal class TextBender(private val context: Context, private val draft: StickerDraft, private val place: StickerPlace) {
    /** How much the text is, while a finger bends it; null while none does. */
    private var bent: Float? = null
    private val finger = FirstFinger()

    val isBending get() = bent != null

    /** Where it is on the sticker; null for what has no curve. */
    fun handleOf(layer: StickerLayer): Pair<Float, Float>? {
        val curve = (layer.content as? StickerText)?.curve
        if (curve == null || curve == TextBend.Curve.NONE) return null
        return layer.handle(place.width, place.height, middleOf(layer))
    }

    private fun middleOf(layer: StickerLayer) =
        if (draft.arriving && draft.motion != null) layer.arrival(place.width, place.height) else layer.center(place.width, place.height)

    /** False if the finger that comes down is not on it. */
    fun start(event: MotionEvent): Boolean {
        val layer = draft.design.layers.getOrNull(draft.picked)?.takeIf { !draft.inking && isOn(event, it) } ?: return false
        val text = layer.content as StickerText
        bent = if (text.curve == TextBend.Curve.RING) abs(text.bendPct).toFloat() else text.bendPct.toFloat()
        finger.follow(event)
        return true
    }

    private fun isOn(event: MotionEvent, layer: StickerLayer): Boolean {
        val (x, y) = handleOf(layer) ?: return false
        val (middleX, middleY) = middleOf(layer)
        // A small text has to be left some room to be dragged by.
        val reach = (hypot(x - middleX, y - middleY) / 2).coerceIn(context.dp(12).toFloat(), context.dp(24).toFloat())
        return hypot(place.x(event.x) - x, place.y(event.y) - y) < reach
    }

    /** Up bends it up, as the text itself has it if it is turned. True once the finger is lifted. */
    fun onTouch(event: MotionEvent): Boolean {
        val layer = draft.design.layers.getOrNull(draft.picked)
        val before = bent
        if (layer != null && before != null && event.actionMasked == MotionEvent.ACTION_MOVE) {
            val turned = layer.angle * PI.toFloat() / 180
            val up = (event.x - finger.x) * sin(turned) - (event.y - finger.y) * cos(turned)
            val now = (before + up / place.height * 200).coerceIn(-100f, 100f)
            bent = now
            draft.changeLayer(draft.picked) { copy(content = (content as? StickerText)?.bent(now) ?: content) }
        }
        finger.follow(event)
        val isLifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (isLifted) bent = null
        return isLifted
    }
}
