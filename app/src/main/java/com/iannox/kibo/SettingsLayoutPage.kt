package com.iannox.kibo

import android.content.Context
import android.graphics.Typeface
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.SettingsActivity.Companion.DARK_SWATCH_COLORS

internal fun SettingsActivity.createLayoutCard(): View {
    val layoutBody = verticalBody()
    layoutBody.addView(createBoolSettingSwitch(
        title = getString(R.string.number_row_letters),
        subtitle = getString(R.string.number_row_letters_desc),
        setting = KiboPrefs.NUMBER_ROW
    ))
    layoutBody.addView(divider())
    layoutBody.addView(createBoolSettingSwitch(
        title = getString(R.string.number_row_symbols),
        subtitle = getString(R.string.number_row_symbols_desc),
        setting = KiboPrefs.SYMBOLS_NUMBER_ROW
    ))
    layoutBody.addView(divider())
    layoutBody.addView(createBoolSettingSwitch(
        title = getString(R.string.split_landscape),
        subtitle = getString(R.string.split_landscape_desc),
        setting = KiboPrefs.SPLIT_LANDSCAPE
    ))
    layoutBody.addView(divider())
    layoutBody.addView(createBoolSettingSwitch(
        title = getString(R.string.one_handed_mode),
        subtitle = getString(R.string.one_handed_mode_desc),
        setting = KiboPrefs.ONE_HANDED
    ))
    layoutBody.addView(divider())
    layoutBody.addView(createIntSettingSlider(
        getString(R.string.one_handed_width), getString(R.string.one_handed_width_desc),
        KiboPrefs.ONE_HANDED_WIDTH_PCT, "%"
    ))
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
        addView(subsectionTitle(getString(R.string.emoji_key)))
        addView(subsectionSubtitle(
            getString(R.string.emoji_key_desc)
        ))
        addView(createSegmentedSelector(
            options = listOf(
                KiboPrefs.EMOJI_KEY_COMMA to getString(R.string.emoji_key_comma),
                KiboPrefs.EMOJI_KEY_OWN to getString(R.string.emoji_key_own),
                KiboPrefs.EMOJI_KEY_NONE to getString(R.string.emoji_key_none)
            ),
            current = { KiboPrefs.EMOJI_KEY_PLACEMENT.get(this@createLayoutCard) }
        ) { placement ->
            KiboPrefs.EMOJI_KEY_PLACEMENT.set(this@createLayoutCard, placement)
        })
    })
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
        addView(subsectionTitle(getString(R.string.numpad_layout)))
        addView(subsectionSubtitle(getString(R.string.numpad_layout_desc)))
        addView(createNumpadLayoutSelector())
    })
    layoutBody.addView(divider())
    val emojiTabSwatches = createColorSwatchRow(
        dialogTitle = getString(R.string.emoji_tab_color),
        current = { KiboPrefs.EMOJI_TAB_COLOR.get(this) },
        onPick = { KiboPrefs.EMOJI_TAB_COLOR.set(this, it) }
    )
    val dynamicTheme = KiboPrefs.THEME_MODE.get(this) == KiboPrefs.THEME_DYNAMIC
    setViewTreeEnabled(emojiTabSwatches, !dynamicTheme)
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
        addView(subsectionTitle(getString(R.string.emoji_category_color)))
        addView(subsectionSubtitle(
            if (dynamicTheme) getString(R.string.color_from_material_you)
            else getString(R.string.emoji_tab_color_desc)
        ))
        addView(emojiTabSwatches)
    })
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
        addView(subsectionTitle(getString(R.string.emoji_abc_key_color)))
        addView(subsectionSubtitle(getString(R.string.emoji_abc_key_color_desc)))
        addView(createColorSwatchRow(
            dialogTitle = getString(R.string.abc_key_color),
            current = { KiboPrefs.EMOJI_ABC_COLOR.get(this@createLayoutCard) },
            presets = DARK_SWATCH_COLORS,
            onPick = { KiboPrefs.EMOJI_ABC_COLOR.set(this@createLayoutCard, it) }
        ))
    })
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
        addView(subsectionTitle(getString(R.string.default_skin_tone)))
        addView(subsectionSubtitle(
            getString(R.string.default_skin_tone_desc)
        ))
        addView(createSegmentedSelector(
            options = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")
                .mapIndexed { tone, modifier -> tone to "👋$modifier" },
            current = { KiboPrefs.EMOJI_DEFAULT_TONE.get(this@createLayoutCard) }
        ) { tone ->
            KiboPrefs.EMOJI_DEFAULT_TONE.set(this@createLayoutCard, tone)
        })
    })
    layoutBody.addView(divider())
    layoutBody.addView(createIntSettingSlider(
        title = getString(R.string.key_row_height),
        subtitle = getString(R.string.key_row_height_desc),
        setting = KiboPrefs.KEY_HEIGHT_DP,
        unit = "dp"
    ))
    layoutBody.addView(divider())
    layoutBody.addView(createIntSettingSlider(
        getString(R.string.bottom_padding),
        getString(R.string.bottom_padding_desc),
        KiboPrefs.KEYBOARD_BOTTOM_PAD_DP,
        "dp"
    ))
    layoutBody.addView(divider())
    layoutBody.addView(subsectionSubtitle(
        getString(R.string.row_heights_desc)
    ))
    val rowNames = listOf(
        getString(R.string.space_bar_row) to getString(R.string.space_bar_row_desc),
        getString(R.string.bottom_letter_row) to getString(R.string.bottom_letter_row_desc),
        getString(R.string.middle_letter_row) to getString(R.string.middle_letter_row_desc),
        getString(R.string.top_letter_row) to getString(R.string.top_letter_row_desc),
        getString(R.string.number_row) to getString(R.string.number_row_desc)
    )
    for (i in rowNames.indices.reversed()) {
        layoutBody.addView(createIntSettingSlider(
            rowNames[i].first, rowNames[i].second, KiboPrefs.ROW_HEIGHT_PCT[i], "%"
        ))
    }
    layoutBody.addView(divider())
    layoutBody.addView(createKeyLayoutEditorSection())

    return createLockableGroupCard(
        title = R.string.page_layout,
        icon = R.drawable.ic_set_keyboard,
        summary = R.string.page_layout_summary,
        body = layoutBody,
        group = KiboPrefs.SettingsGroup.LAYOUT,
        withPreview = true
    )
}

/** The two numeric pads drawn side by side; a tap on one picks it. */
private fun SettingsActivity.createNumpadLayoutSelector(): LinearLayout {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val options = listOf(
        KiboPrefs.NUMPAD_COMPUTER to getString(R.string.numpad_layout_computer),
        KiboPrefs.NUMPAD_PHONE to getString(R.string.numpad_layout_phone)
    )

    val cards = ArrayList<View>(options.size)
    val names = ArrayList<TextView>(options.size)

    fun refresh() {
        val selected = KiboPrefs.NUMPAD_LAYOUT.get(this)
        for (i in options.indices) {
            val active = options[i].first == selected
            cards[i].isSelected = active
            cards[i].background = roundedBox(uiColor(if (active) R.color.key_enter_bg else R.color.key_action_bg), 18)
            names[i].setTextColor(uiColor(if (active) R.color.key_enter_text else R.color.key_text))
        }
    }

    for ((layout, label) in options) {
        val name = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(4))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (cards.isNotEmpty()) marginStart = dp(10)
            }
            contentDescription = label
            addView(NumpadSketchView(this@createNumpadLayoutSelector, layout))
            addView(name)
            setOnClickListener {
                KiboPrefs.NUMPAD_LAYOUT.set(this@createNumpadLayoutSelector, layout)
                refresh()
            }
        }
        names.add(name)
        cards.add(card)
        row.addView(card)
    }
    refresh()
    return row
}

private fun SettingsActivity.createKeyLayoutEditorSection(): LinearLayout {
    var activePage = 1
    var selectedSlot = -1
    var editLang = KiboPrefs.getActiveLanguage(this)

    val wrapper = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    val headerRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    val labelCol = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        }
    }

    labelCol.addView(TextView(this).apply {
        text = getString(R.string.key_positions)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
    })

    labelCol.addView(TextView(this).apply {
        text = getString(R.string.key_positions_desc)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, 0)
    })

    val resetLayoutBtn = Button(this).apply {
        text = getString(R.string.reset)
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        background = roundedBox(uiColor(R.color.key_action_bg), 10)
        setPadding(dp(10), 0, dp(10), 0)
        minimumWidth = 0
        minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34))
    }

    headerRow.addView(labelCol)
    headerRow.addView(resetLayoutBtn)
    wrapper.addView(headerRow)

    val tabsBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        }
    }

    val tabOptions = listOf(1 to "?123", 2 to "=\\<", 0 to "ABC")
    val tabButtons = ArrayList<Button>(tabOptions.size)

    val langBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
    }
    val langButtons = ArrayList<Button>(Languages.SUPPORTED.size)

    val previewGrid = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    val editorBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = roundedBox(uiColor(R.color.key_action_bg), 10)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(8)
        }
    }

    val promptLabel = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    val charInput = EditText(this).apply {
        gravity = Gravity.CENTER
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(1))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_enter_text))
        background = roundedBox(uiColor(R.color.key_enter_bg), 8)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(38)).apply {
            marginEnd = dp(8)
        }
    }

    val applyBtn = Button(this).apply {
        text = getString(R.string.swap)
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_enter_text))
        background = roundedBox(uiColor(R.color.key_enter_bg), 8)
        setPadding(dp(12), 0, dp(12), 0)
        minimumWidth = 0
        minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38))
    }

    editorBar.addView(promptLabel)
    editorBar.addView(charInput)
    editorBar.addView(applyBtn)

    fun refreshLangBar() {
        langBar.visibility = if (activePage == 0) View.VISIBLE else View.GONE
        for ((i, lang) in Languages.SUPPORTED.withIndex()) {
            val sel = lang == editLang
            langButtons[i].setTextColor(uiColor(if (sel) R.color.key_enter_text else R.color.key_text))
            langButtons[i].background = roundedBox(uiColor(if (sel) R.color.key_enter_bg else R.color.key_bg), 16)
        }
    }

    fun refreshTabs() {
        refreshLangBar()
        for (i in tabOptions.indices) {
            val (pageId, _) = tabOptions[i]
            val sel = pageId == activePage
            tabButtons[i].apply {
                setTextColor(uiColor(if (sel) R.color.key_enter_text else R.color.key_text))
                background = roundedBox(
                    uiColor(if (sel) R.color.key_enter_bg else R.color.key_action_bg),
                    10
                )
            }
        }
    }

    fun rebuildPreview() {
        previewGrid.removeAllViews()
        val rowsIndices: List<List<Int>>
        val chars: String

        when (activePage) {
            1 -> {
                chars = CustomLayouts.sym1Chars(this)
                rowsIndices = listOf(
                    (0..9).toList(),
                    (10..16).toList(),
                    listOf(17, 18)
                )
            }
            2 -> {
                chars = CustomLayouts.sym2Chars(this)
                rowsIndices = listOf(
                    (0..9).toList(),
                    (10..19).toList(),
                    (20..26).toList(),
                    listOf(27, 28)
                )
            }
            else -> {
                val rows = CustomLayouts.letterRows(this, editLang)
                chars = rows.joinToString("")
                var start = 0
                rowsIndices = rows.map { row -> (start until start + row.length).toList().also { start += row.length } }
            }
        }

        for (rowSlots in rowsIndices) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(38)
                ).apply {
                    bottomMargin = dp(4)
                }
            }
            for (slot in rowSlots) {
                val ch = chars[slot]
                val isSelected = slot == selectedSlot
                val keyBtn = Button(this).apply {
                    text = ch.toString()
                    isAllCaps = false
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(uiColor(if (isSelected) R.color.key_enter_text else R.color.key_text))
                    background = roundedBox(
                        uiColor(if (isSelected) R.color.key_enter_bg else R.color.key_action_bg),
                        8
                    )
                    setPadding(0, 0, 0, 0)
                    minimumWidth = 0
                    minimumHeight = 0
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        setMargins(dp(2), 0, dp(2), 0)
                    }
                    setOnClickListener {
                        selectedSlot = slot
                        promptLabel.text = getString(R.string.replace_key_with, ch.toString())
                        charInput.setText("")
                        editorBar.visibility = View.VISIBLE
                        rebuildPreview()
                        charInput.requestFocus()
                        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.showSoftInput(charInput, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
                rowView.addView(keyBtn)
            }
            previewGrid.addView(rowView)
        }
    }

    applyBtn.setOnClickListener {
        val entered = charInput.text?.toString()
        if (!entered.isNullOrEmpty() && selectedSlot != -1) {
            val newChar = entered[0]
            if (!newChar.isWhitespace()) {
                if (activePage == 0) {
                    if (KeyboardLayouts.isLetterKey(newChar)) {
                        CustomLayouts.assignLetter(this, editLang, selectedSlot, newChar)
                    } else {
                        showNotice(getString(R.string.key_positions_letters_only), NoticeTone.ERROR)
                    }
                } else {
                    CustomLayouts.assignSymbol(this, activePage, selectedSlot, newChar)
                }
            }
            selectedSlot = -1
            editorBar.visibility = View.GONE
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(charInput.windowToken, 0)
            rebuildPreview()
        }
    }

    for (i in tabOptions.indices) {
        val (pageId, label) = tabOptions[i]
        val btn = Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                if (i > 0) marginStart = dp(6)
            }
            setOnClickListener {
                if (activePage != pageId) {
                    activePage = pageId
                    selectedSlot = -1
                    editorBar.visibility = View.GONE
                    refreshTabs()
                    rebuildPreview()
                }
            }
        }
        tabButtons.add(btn)
        tabsBar.addView(btn)
    }

    resetLayoutBtn.setOnClickListener {
        android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.reset_key_layout))
            .setMessage(getString(R.string.reset_key_layout_message))
            .setPositiveButton(getString(R.string.reset)) { _, _ ->
                CustomLayouts.reset(this)
                selectedSlot = -1
                editorBar.visibility = View.GONE
                rebuildPreview()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    for (lang in Languages.SUPPORTED) {
        val btn = Button(this).apply {
            text = KeyboardLayouts.spaceLabel(lang)
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                if (editLang != lang) {
                    editLang = lang
                    selectedSlot = -1
                    editorBar.visibility = View.GONE
                    refreshLangBar()
                    rebuildPreview()
                }
            }
        }
        langButtons.add(btn)
        langBar.addView(btn)
    }
    langBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
    langBar.addView(TextView(this).apply {
        text = getString(R.string.copy_to)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(14)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener {
            val targets = Languages.SUPPORTED.filter { it != editLang }
            val names = targets.map { KeyboardLayouts.spaceLabel(it) }.toTypedArray()
            val checked = BooleanArray(targets.size)
            android.app.AlertDialog.Builder(this@createKeyLayoutEditorSection)
                .setTitle(getString(R.string.copy_letters_to, KeyboardLayouts.spaceLabel(editLang)))
                .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton(getString(R.string.copy)) { _, _ ->
                    val chosen = targets.filterIndexed { i, _ -> checked[i] }
                    if (chosen.isNotEmpty()) {
                        CustomLayouts.copyLetterRows(this@createKeyLayoutEditorSection, editLang, chosen)
                        showNotice(
                            getString(R.string.layout_copied_to, chosen.joinToString { KeyboardLayouts.spaceLabel(it) }),
                            NoticeTone.SUCCESS
                        )
                    }
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
    })

    refreshTabs()
    rebuildPreview()
    wrapper.addView(tabsBar)
    wrapper.addView(langBar)
    wrapper.addView(previewGrid)
    wrapper.addView(editorBar)
    return wrapper
}
