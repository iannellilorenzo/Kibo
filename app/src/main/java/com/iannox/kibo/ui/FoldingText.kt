package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import com.iannox.kibo.R

/** What a row is about. Where it [folds], a long one shows its beginning, and a tap the rest. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class FoldingText(context: Context) : TextView(context) {
    var folds = false
        set(value) {
            field = value
            foldedFor = NO_WIDTH
            requestLayout()
        }

    /** All it says, even while part of it is out of sight. */
    var whole: CharSequence = ""
        private set
    private var isOpen = false
    // The width the text on show was cut for.
    private var foldedFor = NO_WIDTH
    private var isFolding = false

    override fun setText(text: CharSequence?, type: BufferType?) {
        if (!isFolding) {
            whole = text ?: ""
            foldedFor = NO_WIDTH
        }
        super.setText(text, type)
    }

    /** What a row is for can be read while the row is off. */
    override fun setEnabled(enabled: Boolean) = Unit

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (folds && width != foldedFor) {
            show(whole)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val isLong = lineCount > WHOLE_LINES
            if (isLong && !isOpen) show(beginning())
            contentDescription = if (isLong) whole else null
            if (isLong) setOnClickListener { toggle() } else setOnClickListener(null)
            isClickable = isLong
            foldedFor = width
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun show(text: CharSequence) {
        isFolding = true
        this.text = text
        isFolding = false
    }

    private fun toggle() {
        isOpen = !isOpen
        foldedFor = NO_WIDTH
        requestLayout()
    }

    private fun beginning(): CharSequence {
        val more = context.getString(R.string.read_more)
        val start = layout.getLineStart(FOLDED_LINES - 1)
        val room = layout.width - paint.measureText("$ELLIPSIS $more")
        val fits = paint.breakText(whole, start, whole.length, true, room, null)
        return SpannableStringBuilder(whole, 0, wordEnd(whole, start, start + fits))
            .append(ELLIPSIS).append(' ')
            .append(more, ForegroundColorSpan(context.uiColor(R.color.key_enter_bg)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private companion object {
        const val FOLDED_LINES = 2
        // One more line takes less than a tap.
        const val WHOLE_LINES = 3
        const val NO_WIDTH = -1
        const val ELLIPSIS = "\u2026"
    }
}

/** Where to cut [text], [end] at most, to leave no word halfway; a word that takes all of it from [start] is cut. */
internal fun wordEnd(text: CharSequence, start: Int, end: Int): Int {
    if (end >= text.length) return text.length
    var at = end
    while (at > start && !text[at].isWhitespace()) at--
    if (at == start) return end
    while (at > start && !text[at - 1].isLetterOrDigit() && text[at - 1] != ')') at--
    return if (at == start) end else at
}
