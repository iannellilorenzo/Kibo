package com.iannox.kibo

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView

/** The user's [Stickers] in place of the keys: a tap sends one, holding one offers to delete it. */
internal class StickersPanel(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private val thumbnails = Thumbnails(Stickers.folder(context), MAX_CACHED)
    private var grid: LinearLayout? = null
    private var held: String? = null
    private fun dp(value: Int) = context.dp(value)

    fun build(totalHeightPx: Int): View {
        held = null
        val grid = context.column { setPadding(dp(4), dp(4), dp(4), dp(4)) }
        this.grid = grid
        fill()
        val title = context.textView(context.getString(R.string.stickers), 13f, host.labelFont, palette.barText) {
            setFittingTextSize(13f)
            gravity = Gravity.CENTER
        }
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(grid)
            }, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(title), fullWidth(dp(44)))
        }
    }

    fun detach() {
        grid = null
    }

    private fun fill() {
        val grid = grid ?: return
        grid.removeAllViews()
        val stickers = Stickers.all(context)
        val tiles = listOf(addTile()) + stickers.map(::tile)
        for (some in tiles.chunked(PER_ROW)) grid.addView(context.row {
            for (tile in some) addView(tile, cell())
            repeat(PER_ROW - some.size) { addView(View(context), cell()) }
        }, fullWidth(dp(TILE_DP)))
        if (stickers.isEmpty()) {
            grid.addView(context.textView(context.getString(R.string.stickers_empty), 13f, host.keyFont, palette.barText) {
                setFittingTextSize(13f)
                alpha = 0.7f
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
        }
    }

    private fun cell() = stretched(MATCH).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    private fun addTile() = context.panelIcon(R.drawable.ic_sticker_add, R.string.sticker_add, palette.keyText).apply {
        background = host.keyBackground(KeySpec.STYLE_ACTION)
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            try {
                context.startActivity(Intent(context, StickerPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                // Until the phone is first unlocked there are no pictures to pick, nor the screen that asks for them.
            }
        }
    }

    private fun tile(name: String) = FrameLayout(context).apply {
        contentDescription = context.getString(if (held == name) R.string.sticker_delete else R.string.sticker)
        background = host.keyBackground(KeySpec.STYLE_NORMAL)
        addView(ImageView(context).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            thumbnails.show(name, this)
            if (held == name) alpha = 0.3f
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        if (held == name) addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_sugg_remove)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = context.roundedBox(Color.parseColor("#B3261E"), 22)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            when {
                held == name -> {
                    Stickers.delete(context, name)
                    hold(null)
                }
                held != null -> hold(null)
                !host.perform(SendSticker(name)) ->
                    host.tooltip.flash(this, context.getString(R.string.images_not_accepted), 2500L)
            }
        }
        setOnLongClickListener {
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            hold(name)
            true
        }
    }

    private fun hold(name: String?) {
        held = name
        // Later: the tile that asks is one of those replaced, and is still handling its touch.
        grid?.post(::fill)
    }

    private companion object {
        const val PER_ROW = 4
        const val TILE_DP = 84
        const val MAX_CACHED = 60
    }
}
