package com.iannox.kibo

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

internal fun SettingsActivity.createCorrectionCard(): View {
    val correctionBody = verticalBody()
    val autoCorrectRow = createSwitchRow(
        title = "Auto-correction",
        subtitle = "Replace clear typos with the primary suggestion when a word ends with Space or punctuation",
        initialValue = KiboPrefs.isAutoCorrectEnabled(this)
    ) { checked ->
        KiboPrefs.setAutoCorrectEnabled(this, checked)
    }

    val accentPickerSection = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
    }

    val accentSubtitleView = subsectionSubtitle("")
    accentPickerSection.addView(subsectionTitle("Replacement accent color"))
    accentPickerSection.addView(accentSubtitleView)

    val swatchesRow = createColorSwatchRow(
        dialogTitle = "Accent color",
        current = { KiboPrefs.getSuggestionAccentColor(this) },
        onPick = { KiboPrefs.setSuggestionAccentColor(this, it) }
    )
    accentPickerSection.addView(swatchesRow)

    fun updateAccentPickerState() {
        val suggestionsOn = KiboPrefs.isSuggestionsEnabled(this)
        val isAccentMode = KiboPrefs.getSuggestionHighlightMode(this) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
        val isDynamicTheme = KiboPrefs.getThemeMode(this) == KiboPrefs.THEME_DYNAMIC

        accentSubtitleView.text = when {
            !isAccentMode -> "Switch highlight style to Accent to customize color"
            isDynamicTheme -> "Inherited automatically from Material You wallpaper palette"
            else -> "Choose accent color for static Dark, AMOLED, and Light themes"
        }
        val allowCustomColor = suggestionsOn && isAccentMode && !isDynamicTheme
        setViewTreeEnabled(swatchesRow, allowCustomColor)
    }

    // Segmented selector: Bold (default) vs Accent
    val highlightSelectorContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
    }
    highlightSelectorContainer.addView(subsectionTitle("Replacement highlight style"))
    highlightSelectorContainer.addView(
        subsectionSubtitle("Visual indicator on the primary suggestion that Space will insert")
    )
    highlightSelectorContainer.addView(createSegmentedSelector(
        options = listOf(
            KiboPrefs.SUGGESTION_HIGHLIGHT_BOLD to "Bold",
            KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT to "Accent"
        ),
        current = { KiboPrefs.getSuggestionHighlightMode(this) }
    ) { modeVal ->
        KiboPrefs.setSuggestionHighlightMode(this, modeVal)
        updateAccentPickerState()
    })

    correctionBody.addView(createSwitchRow(
        title = "Suggestion strip",
        subtitle = "Show offline word predictions and corrections above the toolbar",
        initialValue = KiboPrefs.isSuggestionsEnabled(this)
    ) { checked ->
        KiboPrefs.setSuggestionsEnabled(this, checked)
        setViewTreeEnabled(autoCorrectRow, checked)
        updateAccentPickerState()
    })
    correctionBody.addView(divider())
    correctionBody.addView(autoCorrectRow)
    correctionBody.addView(divider())
    correctionBody.addView(createSwitchRow(
        title = "Backspace undoes a correction",
        subtitle = "Right after an auto-correction, Backspace brings back what you typed",
        initialValue = KiboPrefs.isUndoAutoCorrectEnabled(this)
    ) { checked ->
        KiboPrefs.setUndoAutoCorrectEnabled(this, checked)
    })
    correctionBody.addView(divider())
    correctionBody.addView(createSwitchRow(
        title = "Correct the word before a swipe",
        subtitle = "Swiping right after a typed word fixes that word as Space would; off, it stays as typed",
        initialValue = KiboPrefs.isCorrectBeforeGlideEnabled(this)
    ) { checked ->
        KiboPrefs.setCorrectBeforeGlideEnabled(this, checked)
    })
    correctionBody.addView(divider())
    correctionBody.addView(createSwitchRow(
        title = "Split words typed together",
        subtitle = "Offer “ciao come” for “ciaocome”, and correct to it when it is clear",
        initialValue = KiboPrefs.isSplitWordsEnabled(this)
    ) { checked ->
        KiboPrefs.setSplitWordsEnabled(this, checked)
    })
    correctionBody.addView(divider())
    correctionBody.addView(createSwitchRow(
        title = "Emoji suggestions",
        subtitle = "A word that names an emoji offers it in the suggestion bar (pizza \u2192 \uD83C\uDF55); a tap writes it after the word",
        initialValue = KiboPrefs.isEmojiSuggestionsEnabled(this)
    ) { checked ->
        KiboPrefs.setEmojiSuggestionsEnabled(this, checked)
    })
    correctionBody.addView(divider())

    correctionBody.addView(createSwitchRow(
        title = "Auto-capitalization",
        subtitle = "Capitalize first word and after sentence punctuation",
        initialValue = KiboPrefs.isAutoCapsEnabled(this)
    ) { checked ->
        KiboPrefs.setAutoCapsEnabled(this, checked)
    })
    correctionBody.addView(divider())
    correctionBody.addView(createSwitchRow(
        title = "Double-space period",
        subtitle = "Tap Space twice quickly after a word to end the sentence",
        initialValue = KiboPrefs.isDoubleSpacePeriodEnabled(this)
    ) { checked ->
        KiboPrefs.setDoubleSpacePeriodEnabled(this, checked)
    })
    correctionBody.addView(divider())
    correctionBody.addView(createAutoPairSection())
    correctionBody.addView(divider())

    correctionBody.addView(highlightSelectorContainer)
    correctionBody.addView(divider())
    correctionBody.addView(accentPickerSection)
    correctionBody.addView(divider())
    correctionBody.addView(createAutocorrectDiagnostics())
    updateAccentPickerState()
    themeDependentRefreshers += { updateAccentPickerState() }

    return createLockableGroupCard(
        groupTitle = "Text correction",
        icon = R.drawable.ic_set_typing,
        summary = "Autocorrect, suggestions, capitals",
        body = correctionBody,
        group = KiboPrefs.SettingsGroup.TYPING,
        onApplyExtraState = { locked ->
            if (!locked) {
                updateAccentPickerState()
                setViewTreeEnabled(autoCorrectRow, KiboPrefs.isSuggestionsEnabled(this))
            }
        }
    )
}

/** One chip per pair, each turned on or off by itself. */
private fun SettingsActivity.createAutoPairSection(): View {
    val section = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
    }
    section.addView(subsectionTitle("Close brackets and quotes"))
    section.addView(subsectionSubtitle(
        "Typing an opening one writes its pair with the cursor in between, or wraps the selected text. " +
            "Typing the closing one steps over it, and Backspace on an empty pair removes both"
    ))
    val perRow = 4
    for (rowPairs in KiboPrefs.AUTO_PAIRS.chunked(perRow)) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        for ((i, pair) in rowPairs.withIndex()) {
            row.addView(autoPairChip(pair).apply {
                if (i == perRow - 1) (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
            })
        }
        section.addView(row)
    }
    return section
}

private fun SettingsActivity.autoPairChip(pair: String) = TextView(this).apply {
    text = "${pair[0]} ${pair[1]}"
    gravity = Gravity.CENTER
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    typeface = mediumFont
    contentDescription = "Close $pair automatically"
    setPadding(0, dp(10), 0, dp(10))
    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginEnd = dp(6)
    }
    fun render() {
        val on = pair in KiboPrefs.getAutoPairs(this@autoPairChip)
        isSelected = on
        setTextColor(uiColor(if (on) R.color.key_enter_text else R.color.key_text))
        background = rippleBackground(16, uiColor(if (on) R.color.key_enter_bg else R.color.kb_background))
    }
    render()
    setOnClickListener {
        KiboPrefs.setAutoPairEnabled(this@autoPairChip, pair, !isSelected)
        render()
    }
}

/**
 * Type a word (and the one before it) to see how the engine reads it: its candidates with
 * scores and counts, and the score below which letters no dictionary knows are kept.
 */
private fun SettingsActivity.createAutocorrectDiagnostics(): View {
    val section = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
    }
    section.addView(subsectionTitle("Autocorrect diagnostics"))
    section.addView(subsectionSubtitle(
        "Type a word (cjao, say) and the one before it to see the candidates Kibo weighs, with their scores and dictionary counts. " +
            "A word no dictionary knows stays as typed unless a candidate scores above the bar shown"
    ))
    fun input(hintText: String) = EditText(this).apply {
        hint = hintText
        setSingleLine()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(uiColor(R.color.key_text))
        background = roundedBox(uiColor(R.color.key_action_bg), 10)
        setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x80))
        setPadding(dp(12), dp(8), dp(12), dp(8))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
    val prevInput = input("Previous word").apply {
        (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
    }
    val wordInput = input("Typed word")
    section.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(8), 0, dp(8))
        addView(prevInput)
        addView(wordInput)
    })
    val output = TextView(this).apply {
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(uiColor(R.color.key_text))
        setTextIsSelectable(true)
    }
    section.addView(output)
    fun refresh() {
        val typed = wordInput.text?.toString()?.trim().orEmpty()
        val prev = prevInput.text?.toString()?.trim()?.lowercase().orEmpty()
        if (typed.isEmpty()) {
            output.text = ""
            return
        }
        val learned = KiboPrefs.getLearnedWords(this)[KrustBridge.safeLearnableWord(typed.lowercase())]
        val learnedState = when {
            learned == null -> "no"
            learned.confirmed -> "yes (${learned.freq})"
            else -> "pending, needs another use (${learned.freq})"
        }
        output.text = "typed: $typed  after: ${prev.ifEmpty { "-" }}\nlearned from you: $learnedState\n" +
            KrustBridge.safeExplainPrediction(typed, prev)
    }
    section.addView(createActionButton("Copy result") {
        val text = output.text?.toString().orEmpty()
        if (text.isEmpty()) return@createActionButton
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Kibo autocorrect diagnostics", text))
        noticeCopied("Diagnostics copied")
    })
    val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = refresh()
    }
    wordInput.addTextChangedListener(watcher)
    prevInput.addTextChangedListener(watcher)
    return section
}
