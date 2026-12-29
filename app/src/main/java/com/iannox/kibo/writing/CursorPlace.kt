package com.iannox.kibo.writing

import android.graphics.Rect
import android.graphics.RectF
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.InputConnection
import com.iannox.kibo.ui.Timer

/** Where the cursor is on the screen, asked of the app. Not all of them tell, and those that do take a moment. */
internal class CursorPlace(private val timer: Timer, private val connection: () -> InputConnection?) {
    private var waiting: ((Rect?) -> Unit)? = null
    private val giveUp = Runnable { answer(null) }

    /** Null if the app does not tell, or the cursor is out of sight. A new question takes the place of the last. */
    fun find(onFound: (Rect?) -> Unit) {
        waiting = onFound
        if (connection()?.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE) == true) timer.start(giveUp, ANSWER_MS)
        else answer(null)
    }

    fun onTold(info: CursorAnchorInfo) = answer(placeIn(info))

    private fun answer(place: Rect?) {
        timer.cancel(giveUp)
        val asker = waiting
        waiting = null
        asker?.invoke(place)
    }

    private fun placeIn(info: CursorAnchorInfo): Rect? {
        if (info.insertionMarkerFlags and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION == 0) return null
        val marker = with(info) { RectF(insertionMarkerHorizontal, insertionMarkerTop, insertionMarkerHorizontal, insertionMarkerBottom) }
        if (marker.left.isNaN() || marker.top.isNaN() || marker.bottom.isNaN()) return null
        info.matrix.mapRect(marker)
        return Rect().also(marker::roundOut)
    }

    private companion object {
        const val ANSWER_MS = 250L
    }
}
