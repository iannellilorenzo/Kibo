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
    private val reminder = ReminderOffer()

    val hasAny get() = stickers.isNotEmpty() || reminder.shown != null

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
    fun offerReminder(asked: Reminders.Reminder?) = reminder.ask(asked).also { if (it) fill() }

    private fun fill() {
        val row = row ?: return
        row.removeAllViews()
        reminder.shown?.let { row.addView(reminderChip(it)) }
        for (name in stickers) row.addView(stickerButton(name))
    }

    private fun reminderChip(asked: Reminders.Reminder) = ClipAction.of(asked).let { action ->
        pieces.chip(action.moment(context), action.kind.label, action.kind.icon) {
            host.run(Start(action))
            if (reminder.handOver(asked)) {
                fill()
                host.refresh()
            }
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
