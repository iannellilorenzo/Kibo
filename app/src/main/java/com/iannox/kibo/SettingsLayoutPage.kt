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
    layoutBody.addView(createSwitchRow(
        title = "Number row (letters)",
        subtitle = "Pin a dedicated 1-0 row above ABC letters",
        initialValue = KiboPrefs.isNumberRowEnabled(this)
    ) { checked ->
        KiboPrefs.setNumberRowEnabled(this, checked)
    })
    layoutBody.addView(divider())
    layoutBody.addView(createSwitchRow(
        title = "Number row (symbols)",
        subtitle = "Show 1-0 row inside ?123 special characters",
        initialValue = KiboPrefs.isSymbolsNumberRowEnabled(this)
    ) { checked ->
        KiboPrefs.setSymbolsNumberRowEnabled(this, checked)
    })
    layoutBody.addView(divider())
    layoutBody.addView(createSwitchRow(
        title = "Split layout in landscape",
        subtitle = "Separate left and right key clusters on wide screens",
        initialValue = KiboPrefs.isSplitLandscapeEnabled(this)
    ) { checked ->
        KiboPrefs.setSplitLandscapeEnabled(this, checked)
    })
    layoutBody.addView(divider())
    layoutBody.addView(createSwitchRow(
        title = "One-handed mode",
        subtitle = "Narrower keys on one side; the buttons beside them switch sides or go back to " +
            "full width. Also on the toolbar. A landscape split layout takes precedence",
        initialValue = KiboPrefs.isOneHandedEnabled(this)
    ) { checked ->
        KiboPrefs.setOneHandedEnabled(this, checked)
    })
    layoutBody.addView(divider())
    layoutBody.addView(createIntSettingSlider(
        "One-handed width", "How much of the screen the keys take in one-handed mode",
        KiboPrefs.ONE_HANDED_WIDTH_PCT, "%"
    ))
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
        addView(subsectionTitle("Emoji key"))
        addView(subsectionSubtitle(
            "Where the emoji panel opens from: a toolbar button (move it with the other tools), " +
                "a long press on the comma, or a key of its own beside the space bar"
        ))
        addView(createSegmentedSelector(
            options = listOf(
                KiboPrefs.EMOJI_KEY_TOOLBAR to "Toolbar",
                KiboPrefs.EMOJI_KEY_COMMA to "Hold comma",
                KiboPrefs.EMOJI_KEY_OWN to "Own key"
            ),
            current = { KiboPrefs.getEmojiKeyPlacement(this@createLayoutCard) }
        ) { placement ->
            KiboPrefs.setEmojiKeyPlacement(this@createLayoutCard, placement)
        })
    })
    layoutBody.addView(divider())
    val emojiTabSwatches = createColorSwatchRow(
        dialogTitle = "Emoji tab color",
        current = { KiboPrefs.getEmojiTabColor(this) },
        onPick = { KiboPrefs.setEmojiTabColor(this, it) }
    )
    val dynamicTheme = KiboPrefs.getThemeMode(this) == KiboPrefs.THEME_DYNAMIC
    setViewTreeEnabled(emojiTabSwatches, !dynamicTheme)
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
        addView(subsectionTitle("Emoji category color"))
        addView(subsectionSubtitle(
            if (dynamicTheme) "Inherited automatically from Material You wallpaper palette"
            else "Behind the emoji category you are looking at"
        ))
        addView(emojiTabSwatches)
    })
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
        addView(subsectionTitle("Emoji ABC key color"))
        addView(subsectionSubtitle("The key that leaves the emoji panel, in every theme"))
        addView(createColorSwatchRow(
            dialogTitle = "ABC key color",
            current = { KiboPrefs.getEmojiAbcColor(this@createLayoutCard) },
            presets = DARK_SWATCH_COLORS,
            onPick = { KiboPrefs.setEmojiAbcColor(this@createLayoutCard, it) }
        ))
    })
    layoutBody.addView(divider())
    layoutBody.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
        addView(subsectionTitle("Default skin tone"))
        addView(subsectionSubtitle(
            "For every emoji that has skin tones; a tone picked by holding an emoji stays its own"
        ))
        addView(createSegmentedSelector(
            options = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")
                .mapIndexed { tone, modifier -> tone to "👋$modifier" },
            current = { KiboPrefs.getDefaultEmojiTone(this@createLayoutCard) }
        ) { tone ->
            KiboPrefs.setDefaultEmojiTone(this@createLayoutCard, tone)
        })
    })
    layoutBody.addView(divider())
    layoutBody.addView(createPrecisionSliderRow(
        title = "Key row height",
        subtitle = "Vertical height of each keyboard row",
        min = KiboPrefs.MIN_KEY_HEIGHT_DP,
        max = KiboPrefs.MAX_KEY_HEIGHT_DP,
        initial = KiboPrefs.getKeyHeightDp(this),
        unit = "dp"
    ) { valueDp ->
        KiboPrefs.setKeyHeightDp(this, valueDp)
    })
    layoutBody.addView(divider())
    layoutBody.addView(createIntSettingSlider(
        "Bottom padding",
        "Extra space under the keyboard, so the bottom row sits where your thumbs rest",
        KiboPrefs.KEYBOARD_BOTTOM_PAD_DP,
        "dp"
    ))
    layoutBody.addView(divider())
    layoutBody.addView(subsectionSubtitle(
        "Row heights, relative to Key row height: make the rows your thumbs reach most taller"
    ))
    val rowNames = listOf(
        "Space bar row" to "?123, comma, space, period and Enter",
        "Bottom letter row" to "Between Shift and Backspace",
        "Middle letter row" to "The second row of letters",
        "Top letter row" to "The first row of letters",
        "Number row" to "Only shown while the number row is on"
    )
    for (i in rowNames.indices.reversed()) {
        layoutBody.addView(createIntSettingSlider(
            rowNames[i].first, rowNames[i].second, KiboPrefs.ROW_HEIGHT_PCT[i], "%"
        ))
    }
    layoutBody.addView(divider())
    layoutBody.addView(createKeyLayoutEditorSection())

    return createLockableGroupCard(
        groupTitle = "Layout & Geometry",
        icon = R.drawable.ic_set_keyboard,
        summary = "Number rows, one-handed, layouts",
        body = layoutBody,
        group = KiboPrefs.SettingsGroup.LAYOUT,
        withPreview = true
    )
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
        text = "Customize key positions"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
    })

    labelCol.addView(TextView(this).apply {
        text = "Tap any key below and type its replacement (existing keys swap automatically). " +
            "Each language has its own letter layout"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, 0)
    })

    val resetLayoutBtn = Button(this).apply {
        text = "Reset"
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
    val langButtons = ArrayList<Button>(KiboPrefs.SUPPORTED_LANGUAGES.size)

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
        text = "Swap"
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
        for ((i, lang) in KiboPrefs.SUPPORTED_LANGUAGES.withIndex()) {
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
                chars = KiboPrefs.getCustomSym1Chars(this)
                rowsIndices = listOf(
                    (0..9).toList(),
                    (10..16).toList(),
                    listOf(17, 18)
                )
            }
            2 -> {
                chars = KiboPrefs.getCustomSym2Chars(this)
                rowsIndices = listOf(
                    (0..9).toList(),
                    (10..19).toList(),
                    (20..26).toList(),
                    listOf(27, 28)
                )
            }
            else -> {
                val rows = KiboPrefs.getLetterRows(this, editLang)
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
                        promptLabel.text = "Replace '$ch' with:"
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
                        KiboPrefs.assignLetterWithSwap(this, editLang, selectedSlot, newChar)
                    } else {
                        showNotice("Letter keys take a letter or an apostrophe. Symbols go on the symbol pages.", NoticeTone.ERROR)
                    }
                } else {
                    KiboPrefs.assignSymbolWithSwap(this, activePage, selectedSlot, newChar)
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
            .setTitle("Reset key layout?")
            .setMessage("Every language's letters and both symbol pages go back to the standard order.")
            .setPositiveButton("Reset") { _, _ ->
                KiboPrefs.resetCustomLayouts(this)
                selectedSlot = -1
                editorBar.visibility = View.GONE
                rebuildPreview()
            }
            .setNegativeButton("Cancel", null)
            .showStyled()
    }

    for (lang in KiboPrefs.SUPPORTED_LANGUAGES) {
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
        text = "Copy to\u2026"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(14)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener {
            val targets = KiboPrefs.SUPPORTED_LANGUAGES.filter { it != editLang }
            val names = targets.map { KeyboardLayouts.spaceLabel(it) }.toTypedArray()
            val checked = BooleanArray(targets.size)
            android.app.AlertDialog.Builder(this@createKeyLayoutEditorSection)
                .setTitle("Copy the ${KeyboardLayouts.spaceLabel(editLang)} letters to")
                .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton("Copy") { _, _ ->
                    val chosen = targets.filterIndexed { i, _ -> checked[i] }
                    if (chosen.isNotEmpty()) {
                        KiboPrefs.copyLetterRows(this@createKeyLayoutEditorSection, editLang, chosen)
                        showNotice("Layout copied to ${chosen.joinToString { KeyboardLayouts.spaceLabel(it) }}", NoticeTone.SUCCESS)
                    }
                }
                .setNegativeButton("Cancel", null)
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
