package com.iannox.kibo.bar

import android.view.HapticFeedbackConstants
import android.widget.ImageView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.clipboard.ClipAction
import com.iannox.kibo.keyboard.SendSticker
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.row

/** What the last words written offer beside other words: the stickers they call, and an alarm or a timer. */
internal class BarExtras(private val pieces: BarPieces) {
    private val context get() = pieces.context
    private val host get() = pieces.host
    private val thumbnails = Thumbnails(Stickers.folder(context), kept = 8)
    private var row: LinearLayout? = null

    private var stickers: List<String> = emptyList()
    private var reminder: Reminders.Reminder? = null
    // Handing it to the clock may start the field over, with its text still asking for it.
    private var handedReminder: Reminders.Reminder? = null

    val hasAny get() = stickers.isNotEmpty() || reminder != null

    fun build() = context.row {
        isVisible = false
        row = this
        fill()
    }

    fun setVisible(visible: Boolean) {
        row?.isVisible = visible
    }

    /** [names] of their files. True when that changes what the bar shows. */
    fun offerStickers(names: List<String>): Boolean {
        if (names == stickers) return false
        stickers = names
        fill()
        return true
    }

    /** For the clock: what was just written asks for it. True when that changes what the bar shows. */
    fun offerReminder(asked: Reminders.Reminder?): Boolean {
        if (asked == null) handedReminder = null
        val next = asked.takeIf { it != handedReminder }
        if (next == reminder) return false
        reminder = next
        fill()
        return true
    }

    private fun fill() {
        val row = row ?: return
        row.removeAllViews()
        reminder?.let { row.addView(reminderChip(it)) }
        for (name in stickers) row.addView(stickerButton(name))
    }

    private fun reminderChip(asked: Reminders.Reminder) = ClipAction.of(asked).let { action ->
        pieces.chip(action.moment(context), action.kind.label, action.kind.icon) {
            host.run(Start(action))
            handedReminder = asked
            if (offerReminder(asked)) host.refresh()
        }.apply {
            setPadding(context.dp(10), 0, context.dp(10), 0)
            margins { marginStart = context.dp(4) }
        }
    }

    private fun stickerButton(name: String) = ImageView(context).apply {
        contentDescription = context.getString(R.string.sticker)
        thumbnails.show(name, this)
        layoutParams = LinearLayout.LayoutParams(context.dp(40), MATCH).apply { marginStart = context.dp(4) }
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            host.run(SendSticker(name, byWord = true))
        }
    }
}
