package com.iannox.kibo.bar

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped

/** The pill that undoes an autocorrection, beside other readings of the word to pick instead. */
internal class RevertPill(private val pieces: BarPieces) {
    private val context get() = pieces.context
    var original: String? = null
        private set
    var alternatives: List<String> = emptyList()
        private set

    private lateinit var pill: LinearLayout
    private lateinit var label: TextView
    private lateinit var closeButton: TextView

    val isShowing get() = !original.isNullOrEmpty()

    /** Restores [original]; null takes the pill away. */
    fun set(original: String?, alternatives: List<String>) {
        this.original = original
        this.alternatives = if (original == null) emptyList() else alternatives
    }

    fun build(): LinearLayout {
        label = TextView(context).apply {
            setFittingTextSize(BarPieces.PRIMARY_SP)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            compoundDrawablePadding = context.dp(6)
            setPadding(0, 0, context.dp(8), 0)
            // Its weight only takes width away, when a long word would push the ✕ out of the pill.
            layoutParams = LinearLayout.LayoutParams(WRAP, MATCH, 1f)
        }
        closeButton = pieces.closeButton(BarPieces.PRIMARY_SP, startDp = 10) { pieces.host.dismissAutoCorrect() }
        pill = context.row {
            isVisible = false
            setPadding(context.dp(12), 0, context.dp(4), 0)
            layoutParams = wrapped(MATCH)
            addView(label)
            addView(closeButton)
        }
        return pill
    }

    fun hide() {
        pill.isVisible = false
    }

    /** On the correction the cursor is on. */
    fun render(accentColor: Int) {
        val word = original ?: return
        show(word, accentColor, isAlone = alternatives.isEmpty(), closes = true, pieces.host::revertAutoCorrect)
    }

    /** On the one just made, which took [word] away: the next key is enough to dismiss it. */
    fun renderUndo(word: String, accentColor: Int) = show(word, accentColor, isAlone = false, closes = false, pieces.host::undoLastCorrection)

    @SuppressLint("SetTextI18n") // The user's own word, in any language.
    private fun show(word: String, accentColor: Int, isAlone: Boolean, closes: Boolean, onTap: () -> Unit) {
        pill.apply {
            isVisible = true
            background = context.roundedBox(withAlpha(accentColor, 0.15f), 16).apply { setStroke(context.dp(1), accentColor) }
        }
        label.apply {
            text = "\"$word\""
            pieces.setLeadingIcon(this, R.drawable.ic_tb_undo, accentColor)
            maxWidth = if (isAlone) Int.MAX_VALUE else context.dp(BESIDE_OTHERS_DP)
            contentDescription = context.getString(R.string.restore_word, word)
            setTextColor(accentColor)
            pieces.onTap(this, onTap)
        }
        closeButton.setTextColor(accentColor)
        closeButton.isVisible = closes
    }

    private companion object {
        /** Leaves the alternatives beside it room to be read. */
        const val BESIDE_OTHERS_DP = 150
    }
}
