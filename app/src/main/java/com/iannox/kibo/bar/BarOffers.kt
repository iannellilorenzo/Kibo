package com.iannox.kibo.bar

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipFolder
import com.iannox.kibo.clipboard.ClipFolderActivity
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipOffer
import com.iannox.kibo.clipboard.ClipboardHistory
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
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines

/**
 * What the suggestion bar offers in place of words: buttons for selected text, what other apps have
 * for the field, a text its app lost and one just copied.
 */
internal class BarOffers(private val pieces: BarPieces, private val notice: BarNotice) {
    private val context get() = pieces.context
    private val host get() = pieces.host
    private var strip: InlineSuggestionStrip? = null

    private val state = OfferState(pieces.context)

    val hasAny get() = state.hasAny

    /** Whether they take the place of the words, if the bar [hasWords]. */
    fun replaceWords(hasWords: Boolean) = state.replaceWords(hasWords)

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
        state.setInline(views)
        fill()
    }

    /** True when that changes what the bar shows. */
    fun offerFormatting(marks: Boolean, letters: Boolean, lines: List<TextLines.Action>, pins: Boolean) =
        state.setForSelection(marks, letters, lines, pins).also { if (it) fill() }

    /** A text just copied, a tap away from being pasted; null takes it away. */
    fun offerCopied(next: ClipOffer.Copied?) {
        if (state.setCopied(next)) fill()
    }

    /** What was being written here before the app lost it; null takes it away. True when that changes what the bar shows. */
    fun offerLost(text: String?) = state.setLost(text).also { if (it) fill() }

    /** Another field may be the one the copied text is for. */
    fun startField() {
        if (state.startField()) fill()
    }

    /** Something was written. */
    fun preferWords() {
        if (!state.passOn()) return
        fill()
        host.refresh()
    }

    private fun fill() {
        strip?.setOffers(state.all().map(::view))
    }

    private fun view(offer: BarOffer): View = when (offer) {
        is BarOffer.Mark -> markButton(offer.style)
        is BarOffer.Lines -> linesButton(offer.action)
        is BarOffer.Letters -> lettersButton(offer.style)
        BarOffer.PinSelected -> pieces.textButton(context.getString(R.string.pin), onPick = ::pinSelected)
        is BarOffer.Lost -> textChip(offer.text, CommitText(offer.text), R.string.recover_text, R.drawable.ic_sugg_recover)
        is BarOffer.Inline -> offer.view
        is BarOffer.Moment -> offer.action.let { textChip(it.moment(context), Start(it), it.kind.label, it.kind.icon) }
        is BarOffer.Copied ->
            textChip(ClipboardSettings.cleanLinks(context, offer.text), PasteCopied(offer.text), R.string.paste_copied, R.drawable.ic_tb_clipboard)
                .apply { if (ClipboardSettings.CLIP_KEEP_FROM_BAR.get(context)) setOnLongClickListener { askWhereToPin(offer.text) } }
        is BarOffer.Pin -> pieces.textButton(context.getString(R.string.pin)) { pin(offer.text, folder = null) }
        is BarOffer.PinIn -> pieces.textButton(offer.folder.name, oval(offer.folder.color)) { pin(offer.text, offer.folder) }
        is BarOffer.PinInNew -> pieces.textButton(context.getString(R.string.clip_folder_new)) {
            hold(null)
            ClipFolderActivity.open(context, text = offer.text)
        }
        BarOffer.PinNot -> pieces.textButton("✕") { hold(null) }.apply { contentDescription = context.getString(R.string.cancel) }
    }

    private fun pinSelected() {
        val text = host.selectedText()?.trim()
        when {
            text.isNullOrEmpty() -> host.haptic(HapticFeedbackConstants.REJECT)
            ClipFolders.all(context).isEmpty() -> pin(text, folder = null)
            else -> hold(text)
        }
    }

    private fun askWhereToPin(text: String): Boolean {
        host.haptic(HapticFeedbackConstants.LONG_PRESS)
        hold(text)
        return true
    }

    private fun hold(text: String?) {
        state.hold(text)
        fill()
    }

    private fun pin(text: String, folder: ClipFolder?) {
        hold(null)
        val undo = ClipboardHistory.keep(context, text, folder?.id ?: ClipFolders.NONE) ?: return host.haptic(HapticFeedbackConstants.REJECT)
        val shown = BarPieces.startOf(text)
        if (folder == null) notice.announce(R.string.clip_pinned_from_bar, shown, onUndo = undo)
        else notice.announce(R.string.clip_put_in_folder, folder.name, shown, onUndo = undo)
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
        pieces.textButton(context.getString(action.label)) { host.run(Tidy(action)) }.apply { contentDescription = context.getString(action.description) }

    /** Shows the start of [text], which [command] acts on at a tap. */
    private fun textChip(text: String, command: EditorCommand, description: Int, icon: Int) = pieces.chip(text, description, icon) {
        host.run(command)
        // One piece is likely all this field wants: the others wait for the next.
        preferWords()
    }
}
