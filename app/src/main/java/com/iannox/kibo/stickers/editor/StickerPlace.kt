package com.iannox.kibo.stickers.editor

import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View

/** Where the sticker is in its preview, [view], and how large. */
internal class StickerPlace(private val view: View, private val draft: StickerDraft) {
    val width get() = draft.shownWidth
    val height get() = draft.shownHeight
    val left get() = (view.width - width) / 2
    val top get() = (view.height - height) / 2

    /** Square, but for what moves: that has the shape of what is kept of it. */
    fun measure(picture: Bitmap) {
        val (wide, tall) = if (draft.motion == null) 1 to 1 else draft.shown.size(picture.width, picture.height, 1000)
        val scale = minOf(view.width / wide.toFloat(), view.height / tall.toFloat())
        draft.shownWidth = wide * scale
        draft.shownHeight = tall * scale
    }

    /** From the view to the sticker. */
    fun x(viewX: Float) = viewX - left
    fun y(viewY: Float) = viewY - top
}

/** Where the first of the fingers on the preview last was. */
internal class FirstFinger {
    var x = 0f
        private set
    var y = 0f
        private set

    fun follow(event: MotionEvent) {
        // The finger that stays is not where the other one was.
        val finger = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == 0) 1 else 0
        x = event.getX(finger)
        y = event.getY(finger)
    }
}
