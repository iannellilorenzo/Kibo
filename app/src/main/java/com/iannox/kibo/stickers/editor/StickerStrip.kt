package com.iannox.kibo.stickers.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.uiColor

/** The pictures being made into stickers together, each as [draft] makes it. */
@SuppressLint("ViewConstructor")
internal class StickerStrip(context: Context, private val draft: StickerDraft) : HorizontalScrollView(context) {
    private val tiles = context.row()
    private val redraw = Runnable {
        for (i in 0 until tiles.childCount) tiles.getChildAt(i).invalidate()
    }

    init {
        isHorizontalScrollBarEnabled = false
        addView(tiles)
    }

    fun add(picture: Bitmap, moves: Boolean) = tiles.addView(
        Tile(context, picture, moves), LinearLayout.LayoutParams(context.dp(TILE_DP), context.dp(TILE_DP)).apply { marginEnd = context.dp(6) }
    )

    /** Once the finger that changes [draft] rests: all of them at each of its moves would hold it back. */
    fun follow() {
        removeCallbacks(redraw)
        postDelayed(redraw, REST_MS)
    }

    private inner class Tile(context: Context, private val picture: Bitmap, private val moves: Boolean) : View(context) {
        init {
            background = context.roundedBox(context.uiColor(R.color.key_action_bg), 8)
            clipToOutline = true
        }

        override fun onDraw(canvas: Canvas) {
            val design = draft.design
            // What moves has the shape of what it shows, as in the preview.
            val (wide, tall) = if (moves || draft.pace() != null) design.size(picture.width, picture.height, width) else width to height
            canvas.translate((width - wide) / 2f, (height - tall) / 2f)
            canvas.clipRect(0, 0, wide, tall)
            design.draw(canvas, wide.toFloat(), tall.toFloat(), picture)
        }
    }

    private companion object {
        const val TILE_DP = 72
        const val REST_MS = 150L
    }
}
