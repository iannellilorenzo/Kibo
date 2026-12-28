package com.iannox.kibo.bar

import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelBar
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView

/** All the words for where the cursor is, in place of the keys: a tap writes one, holding one offers to remove it. */
internal class MoreWordsPanel(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    private var words = emptyList<String>()
    private var held = ""
    private var onPick: (String) -> Unit = {}
    private var onRemove: (String) -> Unit = {}

    /** Opens on [words], one of which, [held], is the first that may be removed. */
    fun open(words: List<String>, held: String, onPick: (String) -> Unit, onRemove: (String) -> Unit) {
        this.words = words
        this.held = held
        this.onPick = onPick
        this.onRemove = onRemove
        host.switchTo(Panel.MORE_WORDS)
    }

    fun build(totalHeightPx: Int): View {
        val remove = context.textView("", 15f, host.keyFont, removalColorOn(palette.background)) {
            gravity = Gravity.CENTER
            shrinkToFit(maxSp = 15)
            onTap(host) {
                host.switchTo(Panel.NONE)
                onRemove(held)
            }
        }
        showRemoval(remove)
        val rows = context.column {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            for (some in words.chunked(PER_ROW)) addView(context.row {
                for (word in some) addView(button(word, remove), cell())
                repeat(PER_ROW - some.size) { addView(View(context), cell()) }
            }, fullWidth(dp(ROW_DP)))
        }
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(rows)
            }, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(remove, deletes = false), fullWidth(dp(44)))
        }
    }

    private fun cell() = stretched(MATCH).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }

    private fun button(word: String, remove: TextView) = context.textView(word, 16f, host.keyFont, palette.keyText) {
        gravity = Gravity.CENTER
        shrinkToFit(maxSp = 16)
        setPadding(dp(6), 0, dp(6), 0)
        background = host.keyBackground(KeySpec.STYLE_NORMAL)
        onTap(host) {
            host.switchTo(Panel.NONE)
            onPick(word)
        }
        setOnLongClickListener {
            host.haptic(HapticFeedbackConstants.LONG_PRESS)
            held = word
            showRemoval(remove)
            true
        }
    }

    /** Nothing where what was held is no word: an emoji, a sum. */
    private fun showRemoval(remove: TextView) {
        val isWord = SuggestionSlot.isWord(held)
        remove.visibility = if (isWord) View.VISIBLE else View.INVISIBLE
        remove.text = if (isWord) context.getString(R.string.remove_from_suggestions, "“$held”") else ""
    }

    private companion object {
        const val PER_ROW = 3
        const val ROW_DP = 46
    }
}
