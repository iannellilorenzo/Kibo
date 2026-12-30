package com.iannox.kibo.bar

import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.clipboard.ClipAction
import com.iannox.kibo.clipboard.ClipCompletion
import com.iannox.kibo.keyboard.CompleteClip
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.SendSticker
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.stickers.StickerWordsActivity
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.onHeld
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.textView

/** What the last words written offer beside other words: the stickers and the emoji they call, the pinned clips they start, and an alarm or a timer. */
internal class BarExtras(private val pieces: BarPieces) {
    private val context get() = pieces.context
    private val host get() = pieces.host
    private val thumbnails = Thumbnails(Stickers.folder(context), kept = 8)
    private var row: LinearLayout? = null

    private var stickers: List<String> = emptyList()
    private var emoji: List<String> = emptyList()
    private var clips: List<ClipCompletion> = emptyList()
    private val reminder = ReminderOffer()

    val hasAny get() = stickers.isNotEmpty() || emoji.isNotEmpty() || clips.isNotEmpty() || reminder.shown != null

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

    /** True when that changes what the bar shows. */
    fun offerEmoji(called: List<String>): Boolean {
        if (called == emoji) return false
        emoji = called
        fill()
        return true
    }

    /** True when that changes what the bar shows. */
    fun offerClips(started: List<ClipCompletion>): Boolean {
        if (started == clips) return false
        clips = started
        fill()
        return true
    }

    /** For the clock: what was just written asks for it. True when that changes what the bar shows. */
    fun offerReminder(asked: Reminders.Reminder?) = reminder.ask(asked).also { if (it) fill() }

    private fun fill() {
        val row = row ?: return
        row.removeAllViews()
        reminder.shown?.let { row.addView(reminderChip(it)) }
        for (clip in clips) row.addView(clipChip(clip))
        for (one in emoji) row.addView(emojiButton(one))
        for (name in stickers) row.addView(stickerButton(name))
    }

    private fun reminderChip(asked: Reminders.Reminder) = ClipAction.of(asked).let { action ->
        pieces.chip(action.moment(context), action.kind.label, action.kind.icon) {
            host.run(Start(action))
            if (reminder.handOver(asked)) {
                fill()
                host.refresh()
            }
        }.besideWords()
    }

    // Two may start alike, and need some room to tell which is which.
    private fun clipChip(clip: ClipCompletion) = pieces.chip(clip.text, R.string.paste_copied, R.drawable.ic_tb_clipboard) {
        host.run(CompleteClip(clip))
    }.besideWords().apply { maxWidth = context.dp(if (clips.size > 1) 116 else 168) }

    private fun TextView.besideWords() = apply {
        setPadding(context.dp(10), 0, context.dp(10), 0)
        margins { marginStart = context.dp(4) }
    }

    /** As large as among the words, or as several in a row need. */
    private fun emojiButton(emoji: String) = context.textView(emoji, BarPieces.SECONDARY_SP, color = pieces.palette.barText) {
        gravity = Gravity.CENTER
        maxLines = 1
        minimumWidth = context.dp(40)
        layoutParams = LinearLayout.LayoutParams(WRAP, MATCH).apply { marginStart = context.dp(4) }
        setOnClickListener {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            host.pick(emoji)
        }
        onHeld(KeyboardSettings.BAR_HOLD_MS.get(context).toLong()) {
            host.showEmojiMenu(emoji, this).also { if (it) host.haptic(HapticFeedbackConstants.LONG_PRESS) }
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
        onHeld(KeyboardSettings.BAR_HOLD_MS.get(context).toLong()) {
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            StickerWordsActivity.open(context, listOf(name))
            true
        }
    }
}
