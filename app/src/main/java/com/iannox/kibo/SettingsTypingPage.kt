package com.iannox.kibo

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.textservice.TextServicesManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.learning.LearnedWords

internal fun SettingsActivity.createCorrectionCard(): View {
    val correctionBody = verticalBody()
    val autoCorrectRow = createBoolSettingSwitch(
        title = getString(R.string.auto_correction),
        subtitle = getString(R.string.auto_correction_desc),
        setting = KiboPrefs.AUTO_CORRECT_ENABLED
    )

    val accentPickerSection = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
    }

    val accentSubtitleView = subsectionSubtitle("")
    accentPickerSection.addView(subsectionTitle(getString(R.string.replacement_accent_color)))
    accentPickerSection.addView(accentSubtitleView)

    val swatchesRow = createColorSwatchRow(
        dialogTitle = getString(R.string.accent_color),
        current = { KiboPrefs.SUGGESTION_ACCENT_COLOR.get(this) },
        onPick = { KiboPrefs.SUGGESTION_ACCENT_COLOR.set(this, it) }
    )
    accentPickerSection.addView(swatchesRow)

    fun updateAccentPickerState() {
        val suggestionsOn = KiboPrefs.SUGGESTIONS_ENABLED.get(this)
        val isAccentMode = KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(this) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
        val isDynamicTheme = KiboPrefs.THEME_MODE.get(this) == KiboPrefs.THEME_DYNAMIC

        accentSubtitleView.text = when {
            !isAccentMode -> getString(R.string.accent_color_needs_accent)
            isDynamicTheme -> getString(R.string.color_from_material_you)
            else -> getString(R.string.accent_color_desc)
        }
        val allowCustomColor = suggestionsOn && isAccentMode && !isDynamicTheme
        setViewTreeEnabled(swatchesRow, allowCustomColor)
    }

    // Segmented selector: Bold (default) vs Accent
    val highlightSelectorContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
    }
    highlightSelectorContainer.addView(subsectionTitle(getString(R.string.highlight_style)))
    highlightSelectorContainer.addView(
        subsectionSubtitle(getString(R.string.highlight_style_desc))
    )
    highlightSelectorContainer.addView(createSegmentedSelector(
        options = listOf(
            KiboPrefs.SUGGESTION_HIGHLIGHT_BOLD to getString(R.string.highlight_bold),
            KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT to getString(R.string.highlight_accent)
        ),
        current = { KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.get(this) }
    ) { modeVal ->
        KiboPrefs.SUGGESTION_HIGHLIGHT_MODE.set(this, modeVal)
        updateAccentPickerState()
    })

    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.suggestion_strip),
        subtitle = getString(R.string.suggestion_strip_desc),
        setting = KiboPrefs.SUGGESTIONS_ENABLED
    ) { checked ->
        setViewTreeEnabled(autoCorrectRow, checked)
        updateAccentPickerState()
    })
    correctionBody.addView(divider())
    correctionBody.addView(autoCorrectRow)
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.inline_autofill),
        subtitle = getString(R.string.inline_autofill_desc),
        setting = KiboPrefs.INLINE_AUTOFILL
    ))
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.undo_autocorrect),
        subtitle = getString(R.string.undo_autocorrect_desc),
        setting = KiboPrefs.UNDO_AUTOCORRECT
    ))
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.correct_before_glide),
        subtitle = getString(R.string.correct_before_glide_desc),
        setting = KiboPrefs.CORRECT_BEFORE_GLIDE
    ))
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.split_words),
        subtitle = getString(R.string.split_words_desc),
        setting = KiboPrefs.SPLIT_WORDS
    ))
    correctionBody.addView(divider())
    correctionBody.addView(createLanguagesTogetherSection())
    correctionBody.addView(divider())
    correctionBody.addView(createSpellCheckerSection())
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.language_per_app),
        subtitle = getString(R.string.language_per_app_desc),
        setting = KiboPrefs.LANGUAGE_PER_APP
    ))
    correctionBody.addView(createRememberedLanguagesRow())
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.emoji_suggestions),
        subtitle = getString(R.string.emoji_suggestions_desc),
        setting = KiboPrefs.EMOJI_SUGGESTIONS
    ))
    correctionBody.addView(divider())

    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.auto_capitalization),
        subtitle = getString(R.string.auto_capitalization_desc),
        setting = KiboPrefs.AUTO_CAPS
    ))
    correctionBody.addView(divider())
    correctionBody.addView(createBoolSettingSwitch(
        title = getString(R.string.double_space_period),
        subtitle = getString(R.string.double_space_period_desc),
        setting = KiboPrefs.DOUBLE_SPACE_PERIOD
    ))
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
        title = R.string.page_typing,
        icon = R.drawable.ic_set_typing,
        summary = R.string.page_typing_summary,
        body = correctionBody,
        group = KiboPrefs.SettingsGroup.TYPING,
        onApplyExtraState = { locked ->
            if (!locked) {
                updateAccentPickerState()
                setViewTreeEnabled(autoCorrectRow, KiboPrefs.SUGGESTIONS_ENABLED.get(this))
            }
        }
    )
}

/** Android has one spell checker, picked on a page of its settings: here is whether it is Kibo's. */
private fun SettingsActivity.createSpellCheckerSection(): View = verticalBody().apply {
    setPadding(0, dp(8), 0, 0)
    addView(subsectionTitle(getString(R.string.spell_checker)))
    addView(subsectionSubtitle(getString(R.string.spell_checker_desc)))
    val state = subsectionSubtitle("").apply { typeface = mediumFont }
    addView(state)
    refreshSpellCheckerState = {
        val services = getSystemService(TextServicesManager::class.java)
        val inUse = services.isSpellCheckerEnabled && services.currentSpellCheckerInfo?.packageName == packageName
        state.text = getString(if (inUse) R.string.spell_checker_on else R.string.spell_checker_off)
    }
    refreshSpellCheckerState?.invoke()
    addView(createActionButton(getString(R.string.spell_checker_choose)) {
        // Android has no public way to this page; the page of the keyboards is the closest that has one.
        val page = Intent().setClassName("com.android.settings", "com.android.settings.Settings\$SpellCheckersSettingsActivity")
        try {
            startActivity(page)
        } catch (e: RuntimeException) {
            // Missing on this phone, or closed to other apps.
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
    })
}

/** One chip per language; the keyboard on any of those picked writes in all of them. */
private fun SettingsActivity.createLanguagesTogetherSection(): View {
    val setting = KiboPrefs.LANGUAGES_TOGETHER
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        addView(subsectionTitle(getString(R.string.languages_together)))
        addView(subsectionSubtitle(getString(R.string.languages_together_desc)))
        addView(LinearLayout(context).apply {
            setPadding(0, dp(6), 0, 0)
            for (lang in Languages.SUPPORTED) {
                val bit = Languages.mask(lang)
                addView(toggleChip(
                    label = lang,
                    description = KeyboardLayouts.spaceLabel(lang),
                    isOn = { setting.get(context) and bit != 0 },
                    toggle = { setting.set(context, setting.get(context) xor bit) }
                ).apply {
                    if (lang == Languages.SUPPORTED.last()) (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
                })
            }
        })
    }
}

/** One chip per pair, each turned on or off by itself. */
private fun SettingsActivity.createAutoPairSection(): View {
    val section = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
    }
    section.addView(subsectionTitle(getString(R.string.auto_pairs)))
    section.addView(subsectionSubtitle(
        getString(R.string.auto_pairs_desc)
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
            row.addView(toggleChip(
                label = "${pair[0]} ${pair[1]}",
                description = getString(R.string.close_pair, pair),
                isOn = { pair in KiboPrefs.getAutoPairs(this) },
                toggle = { KiboPrefs.setAutoPairEnabled(this, pair, pair !in KiboPrefs.getAutoPairs(this)) }
            ).apply {
                if (i == perRow - 1) (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
            })
        }
        section.addView(row)
    }
    return section
}

private fun SettingsActivity.toggleChip(
    label: String,
    description: String,
    isOn: () -> Boolean,
    toggle: () -> Unit
) = TextView(this).apply {
    text = label
    gravity = Gravity.CENTER
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    typeface = mediumFont
    contentDescription = description
    setPadding(0, dp(10), 0, dp(10))
    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginEnd = dp(6)
    }
    fun render() {
        val on = isOn()
        isSelected = on
        setTextColor(uiColor(if (on) R.color.key_enter_text else R.color.key_text))
        background = rippleBackground(16, uiColor(if (on) R.color.key_enter_bg else R.color.kb_background))
    }
    render()
    setOnClickListener {
        toggle()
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
    section.addView(subsectionTitle(getString(R.string.autocorrect_diagnostics)))
    section.addView(subsectionSubtitle(
        getString(R.string.autocorrect_diagnostics_desc)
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
    val prevInput = input(getString(R.string.tool_word_left)).apply {
        (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
    }
    val wordInput = input(getString(R.string.typed_word))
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
        val learned = LearnedWords.words(this)[KrustBridge.safeLearnableWord(typed.lowercase())]
        val learnedState = when {
            learned == null -> "no"
            learned.confirmed -> "yes (${learned.freq})"
            else -> "pending, needs another use (${learned.freq})"
        }
        output.text = "typed: $typed  after: ${prev.ifEmpty { "-" }}\nlearned from you: $learnedState\n" +
            KrustBridge.safeExplainPrediction(typed, prev)
    }
    section.addView(createActionButton(getString(R.string.copy_result)) {
        val text = output.text?.toString().orEmpty()
        if (text.isEmpty()) return@createActionButton
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Kibo autocorrect diagnostics", text))
        noticeCopied(getString(R.string.diagnostics_copied))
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
