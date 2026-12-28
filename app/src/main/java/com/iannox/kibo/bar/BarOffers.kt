package com.iannox.kibo.bar

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipAction
import com.iannox.kibo.clipboard.ClipOffer
import com.iannox.kibo.clipboard.ClipPieces
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.keyboard.CommitText
import com.iannox.kibo.keyboard.Decorate
import com.iannox.kibo.keyboard.EditorCommand
import com.iannox.kibo.keyboard.Format
import com.iannox.kibo.keyboard.PasteCopied
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.keyboard.Tidy
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.wrapped
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines

/**
 * What the suggestion bar offers in place of words: buttons for selected text, what other apps have
 * for the field, a text its app lost and one just copied.
 */
internal class BarOffers(private val pieces: BarPieces) {
    private val context get() = pieces.context
    private val host get() = pieces.host
    private var strip: InlineSuggestionStrip? = null

    /** Views other apps draw for the field, each a tap away from filling it. */
    private var inline: List<View> = emptyList()
    // The user typed on past them: words, once there are any, matter more.
    private var wordsFirst = false

    private var marks = false
    private var letters = false
    private var lines = emptyList<TextLines.Action>()
    private val hasSelectionButtons get() = marks || letters || lines.isNotEmpty()

    private var lost: String? = null

    private var copied: ClipOffer.Copied? = null
    /** What it was likely copied for, then all of it. */
    private var copiedPieces: List<String> = emptyList()
    /** For the calendar or the clock. */
    private var copiedMoment: ClipAction? = null
    // Written on without pasting it: not what this field was waiting for.
    private var copiedPassed = false
    private val showsCopied get() = copied != null && !copiedPassed

    private val hasOwn get() = hasSelectionButtons || lost != null || showsCopied
    val hasAny get() = hasOwn || inline.isNotEmpty()

    /** Whether they take the place of the words, if the bar [hasWords]. */
    fun replaceWords(hasWords: Boolean) = hasOwn || inline.isNotEmpty() && !(wordsFirst && hasWords)

    fun build() = InlineSuggestionStrip(context).apply {
        isVisible = false
        layoutParams = stretched(context.dp(InlineAutofill.CHIP_HEIGHT_DP))
        strip = this
        fill()
    }

    fun setVisible(visible: Boolean) {
        strip?.isVisible = visible
    }

    fun setInline(views: List<View>) {
        inline = views
        wordsFirst = false
        fill()
    }

    /** True when that changes what the bar shows. */
    fun offerFormatting(marks: Boolean, letters: Boolean, lines: List<TextLines.Action>): Boolean {
        if (marks == this.marks && letters == this.letters && lines == this.lines) return false
        this.marks = marks
        this.letters = letters
        this.lines = lines
        fill()
        return true
    }

    /** A text just copied, a tap away from being pasted; null takes it away. */
    fun offerCopied(next: ClipOffer.Copied?) {
        if (next === copied) return
        copied = next
        val parts = if (next != null && ClipboardSettings.CLIPBOARD_PIECES.get(context)) ClipPieces.of(next.text) else emptyList()
        copiedPieces = parts.take(MAX_PIECES) + listOfNotNull(next?.text)
        copiedMoment = next?.let { ClipAction.timely(context, it.text, it.copiedAtMs, inBar = true) }
        copiedPassed = false
        fill()
    }

    /** What was being written here before the app lost it; null takes it away. True when that changes what the bar shows. */
    fun offerLost(text: String?): Boolean {
        if (text == lost) return false
        lost = text
        fill()
        return true
    }

    /** Another field may be the one the copied text is for. */
    fun startField() {
        if (!copiedPassed) return
        copiedPassed = false
        fill()
    }

    /** Something was written. */
    fun preferWords() {
        wordsFirst = true
        if (!showsCopied && lost == null) return
        copiedPassed = true
        lost = null
        fill()
        host.refresh()
    }

    private fun fill() {
        val strip = strip ?: return
        val views = ArrayList<View>()
        if (marks) TextFormat.Style.entries.mapTo(views, ::markButton)
        lines.mapTo(views, ::linesButton)
        lost?.let { views += textChip(it, CommitText(it), R.string.recover_text, R.drawable.ic_sugg_recover) }
        views += inline
        if (showsCopied) {
            copiedMoment?.let { views += textChip(it.moment(context), Start(it), it.kind.label, it.kind.icon) }
            copiedPieces.mapTo(views) {
                textChip(ClipboardSettings.cleanLinks(context, it), PasteCopied(it), R.string.paste_copied, R.drawable.ic_tb_clipboard)
            }
        }
        // The many letters come last: text is also selected to paste over it.
        if (letters) FancyText.Style.entries.mapTo(views, ::lettersButton)
        strip.setOffers(views)
    }

    private fun markButton(style: TextFormat.Style): TextView {
        val (letter, name, look) = when (style) {
            TextFormat.Style.BOLD -> Triple(R.string.format_bold_letter, R.string.format_bold, StyleSpan(Typeface.BOLD))
            TextFormat.Style.ITALIC -> Triple(R.string.format_italic_letter, R.string.format_italic, StyleSpan(Typeface.ITALIC))
            TextFormat.Style.STRIKETHROUGH ->
                Triple(R.string.format_strikethrough_letter, R.string.format_strikethrough, StrikethroughSpan())
        }
        val shown = SpannableString(context.getString(letter)).apply { setSpan(look, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return pieces.selectionButton(shown, name) { host.run(Format(style)) }
    }

    private fun lettersButton(style: FancyText.Style) =
        pieces.selectionButton(FancyText.toggle("Aa", style), style.label) { host.run(Decorate(style)) }

    private fun linesButton(action: TextLines.Action) =
        pieces.selectionButton(context.getString(action.label), action.description) { host.run(Tidy(action)) }.apply {
            minWidth = context.dp(56)
            setPadding(context.dp(12), 0, context.dp(12), 0)
            layoutParams = wrapped(context.dp(InlineAutofill.CHIP_HEIGHT_DP))
        }

    /** Shows the start of [text], which [command] acts on at a tap. */
    private fun textChip(text: String, command: EditorCommand, description: Int, icon: Int) = pieces.chip(text, description, icon) {
        host.run(command)
        // One piece is likely all this field wants: the others wait for the next.
        preferWords()
    }

    private companion object {
        const val MAX_PIECES = 3
    }
}
