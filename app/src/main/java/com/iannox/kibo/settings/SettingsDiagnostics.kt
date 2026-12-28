package com.iannox.kibo.settings

import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.learning.LearnedWords
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.onTextChanged
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha

/**
 * Type a word (and the one before it) to see how the engine reads it: its candidates with
 * scores and counts, and the score below which letters no dictionary knows are kept.
 */
internal fun SettingsActivity.createAutocorrectDiagnostics(): View {
    val prevInput = diagnosticsInput(R.string.tool_word_left).margins { marginEnd = dp(8) }
    val wordInput = diagnosticsInput(R.string.typed_word)
    val output = textView("", 12f, Typeface.MONOSPACE) { setTextIsSelectable(true) }
    fun refresh() {
        output.text = explainTyped(
            typed = wordInput.text.toString().trim(),
            prev = prevInput.text.toString().trim().lowercase()
        )
    }
    wordInput.onTextChanged { refresh() }
    prevInput.onTextChanged { refresh() }
    return titledSection(
        R.string.autocorrect_diagnostics, R.string.autocorrect_diagnostics_desc,
        LinearLayout(this).apply {
            setPadding(0, dp(8), 0, dp(8))
            addView(prevInput)
            addView(wordInput)
        },
        output,
        actionButton(getString(R.string.copy_result)) {
            if (output.text.isNotEmpty()) {
                copyText("Kibo autocorrect diagnostics", output.text.toString(), getString(R.string.diagnostics_copied))
            }
        },
        bottomDp = 8
    )
}

private fun SettingsActivity.explainTyped(typed: String, prev: String): String {
    if (typed.isEmpty()) return ""
    val learned = LearnedWords.words(this)[KrustBridge.safeLearnableWord(typed.lowercase())]
    val learnedState = when {
        learned == null -> "no"
        learned.confirmed -> "yes (${learned.freq})"
        else -> "pending, needs another use (${learned.freq})"
    }
    return "typed: $typed  after: ${prev.ifEmpty { "-" }}\nlearned from you: $learnedState\n" +
        KrustBridge.safeExplainPrediction(typed, prev)
}

private fun SettingsActivity.diagnosticsInput(hint: Int) = EditText(this).apply {
    this.hint = getString(hint)
    setSingleLine()
    textSize = 14f
    setTextColor(uiColor(R.color.key_text))
    background = roundedBox(uiColor(R.color.key_action_bg), 10)
    setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x80))
    setPadding(dp(12), dp(8), dp(12), dp(8))
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    layoutParams = stretched()
}
