package com.iannox.kibo

import android.graphics.Typeface
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal fun SettingsActivity.createAppearanceCard(): View {
    val appearanceBody = verticalBody()
    appearanceBody.addView(createThemeSelectorRow(
        initialMode = KiboPrefs.getThemeMode(this)
    ) { selectedMode ->
        KiboPrefs.setThemeMode(this, selectedMode)
        themeDependentRefreshers.forEach { it() }
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(createSwitchRow(
        title = "AMOLED settings",
        subtitle = "Pure black, always dark Settings screens",
        initialValue = KiboPrefs.isSettingsAmoledEnabled(this)
    ) { checked ->
        KiboPrefs.setSettingsAmoledEnabled(this, checked)
        // Every color on screen was resolved under the old theme.
        recreate()
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(createSwitchRow(
        title = "Key borders",
        subtitle = "Draw subtle 1dp outlines around keys",
        initialValue = KiboPrefs.isKeyBordersEnabled(this)
    ) { checked ->
        KiboPrefs.setKeyBordersEnabled(this, checked)
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(createSwitchRow(
        title = "Key press preview",
        subtitle = "Show floating character bubble above pressed keys",
        initialValue = KiboPrefs.isKeyPreviewEnabled(this)
    ) { checked ->
        KiboPrefs.setKeyPreviewEnabled(this, checked)
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(createSwitchRow(
        title = "Animations",
        subtitle = "Scale keys as you press them and fade the suggestion row when it changes",
        initialValue = KiboPrefs.isAnimationsEnabled(this)
    ) { checked ->
        KiboPrefs.setAnimationsEnabled(this, checked)
    })
    // Picking a corner character only matters while the corner shows it or a swipe up types it.
    val cornerCharsGroup = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(divider())
        addView(createTapRow("Corner characters", ::swipeUpCharsSummary, ::showSwipeUpCharsDialog))
    }
    fun updateCornerCharsGroup() {
        val used = KiboPrefs.isKeyHintsEnabled(this) || KiboPrefs.isSwipeUpAlternateEnabled(this)
        val visibility = if (used) View.VISIBLE else View.GONE
        // A search hiding the row restores its old visibility when cleared, so update that instead.
        if (cornerCharsGroup in hiddenBySearch) {
            hiddenBySearch[cornerCharsGroup] = visibility
        } else {
            cornerCharsGroup.visibility = visibility
        }
    }
    updateCornerCharsGroup()
    appearanceBody.addView(divider())
    appearanceBody.addView(createSwitchRow(
        title = "Key hints",
        subtitle = "Show each letter's corner character, like the 1 on q",
        initialValue = KiboPrefs.isKeyHintsEnabled(this)
    ) { checked ->
        KiboPrefs.setKeyHintsEnabled(this, checked)
        updateCornerCharsGroup()
    })
    val swipeUpPreviewRow = createSwitchRow(
        title = "Preview the swipe-up character",
        subtitle = "Show it above the key while a swipe up will type it",
        initialValue = KiboPrefs.isSwipeUpPreviewEnabled(this)
    ) { checked ->
        KiboPrefs.setSwipeUpPreviewEnabled(this, checked)
    }
    appearanceBody.addView(divider())
    appearanceBody.addView(createSwitchRow(
        title = "Swipe up for the corner character",
        subtitle = "A quick swipe up on a letter types its corner character, without holding",
        initialValue = KiboPrefs.isSwipeUpAlternateEnabled(this)
    ) { checked ->
        KiboPrefs.setSwipeUpAlternateEnabled(this, checked)
        setViewTreeEnabled(swipeUpPreviewRow, checked)
        updateCornerCharsGroup()
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(swipeUpPreviewRow)
    appearanceBody.addView(cornerCharsGroup)
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        "Key corner radius", "From square keys to round pills", KiboPrefs.KEY_CORNER_RADIUS_DP, "dp"
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        "Key spacing", "Gap between neighbouring keys", KiboPrefs.KEY_GAP_DP, "dp"
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        "Key label size", "Scale of letters and key labels", KiboPrefs.KEY_LABEL_SCALE_PCT, "%"
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        "Glide trail width", "Thickness of the trail drawn while swiping", KiboPrefs.GLIDE_TRAIL_WIDTH_PCT, "%"
    ))

    return createLockableGroupCard(
        groupTitle = "Appearance & Theme",
        icon = R.drawable.ic_set_palette,
        summary = "Theme, key style, glide trail",
        body = appearanceBody,
        group = KiboPrefs.SettingsGroup.APPEARANCE,
        withPreview = true
    ) { locked ->
        // Unlocking enables the whole card: the preview still depends on swipe up being on.
        if (!locked) setViewTreeEnabled(swipeUpPreviewRow, KiboPrefs.isSwipeUpAlternateEnabled(this))
    }
}

private fun SettingsActivity.createThemeSelectorRow(
    initialMode: Int,
    onThemeSelected: (Int) -> Unit
): LinearLayout {
    var current = initialMode
    val options = listOf(
        KiboPrefs.THEME_DYNAMIC to "Dynamic",
        KiboPrefs.THEME_DARK to "Dark",
        KiboPrefs.THEME_AMOLED to "AMOLED",
        KiboPrefs.THEME_LIGHT to "Light"
    )
    val buttons = ArrayList<Button>(options.size)

    val wrapper = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    wrapper.addView(TextView(this).apply {
        text = "Color theme"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
    })

    wrapper.addView(TextView(this).apply {
        text = "Material You wallpaper palette or fixed dark/light theme"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, dp(10))
    })

    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    fun refreshButtons() {
        for (i in options.indices) {
            val (mode, _) = options[i]
            val selected = mode == current
            buttons[i].apply {
                setTextColor(uiColor(if (selected) R.color.key_enter_text else R.color.key_text))
                background = roundedBox(
                    uiColor(if (selected) R.color.key_enter_bg else R.color.key_action_bg),
                    20
                )
            }
        }
    }

    for (i in options.indices) {
        val (mode, label) = options[i]
        val btn = Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, dp(4), 0)
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                if (i > 0) marginStart = dp(6)
            }
            setOnClickListener {
                if (current != mode) {
                    current = mode
                    refreshButtons()
                    onThemeSelected(mode)
                }
            }
        }
        buttons.add(btn)
        bar.addView(btn)
    }

    refreshButtons()
    wrapper.addView(bar)
    return wrapper
}

/** A row that opens a dialog; [subtitle] is read again whenever a setting changes. */
private fun SettingsActivity.createTapRow(title: String, subtitle: () -> String, onClick: () -> Unit): LinearLayout {
    val summary = TextView(this).apply {
        text = subtitle()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, 0)
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(this@createTapRow).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = mediumFont
            setTextColor(uiColor(R.color.key_text))
        })
        addView(summary)
        background = rippleBackground(14)
        setPadding(0, dp(6), 0, dp(6))
        setOnClickListener { onClick() }
    }.also { tapRowRefreshers.add { summary.text = subtitle() } }
}

private fun SettingsActivity.swipeUpCharsSummary(): String = when (val picked = KiboPrefs.getSwipeUpChoices(this).size) {
    0 -> "Pick which long-press character each letter shows in its corner and types on a swipe up, " +
        "here or by tapping a letter in the preview"
    1 -> "1 letter uses a character you picked"
    else -> "$picked letters use a character you picked"
}

// Candidates come from the active language and layout; a pick they stop offering is skipped, not lost.
private fun SettingsActivity.showSwipeUpCharsDialog() {
    val lang = KiboPrefs.getActiveLanguage(this)
    val rows = KiboPrefs.getLetterRows(this, lang)
    val topRow = rows.first()
    val choices = KiboPrefs.getSwipeUpChoices(this)
    val letters = rows.joinToString("").filter {
        !KeyboardLayouts.letterAlternates(it.code, lang, false, topRow).isNullOrEmpty()
    }
    val labels = letters.map { ch ->
        val hint = KeyboardLayouts.letterHint(ch.code, lang, false, topRow, choices[ch])
        if (hint == choices[ch]) "$ch   →   $hint   (picked)" else "$ch   →   $hint"
    }
    val builder = android.app.AlertDialog.Builder(this)
        .setTitle("Corner characters")
        .setItems(labels.toTypedArray()) { _, which -> showSwipeUpCharPicker(letters[which], lang, topRow, backToList = true) }
        .setNegativeButton("Done", null)
    if (choices.isNotEmpty()) {
        builder.setNeutralButton("Reset all") { _, _ -> KiboPrefs.clearSwipeUpChoices(this) }
    }
    builder.showStyled()
}

private fun SettingsActivity.showSwipeUpCharPicker(letter: Char, lang: String, topRow: String, backToList: Boolean) {
    val options = KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).orEmpty()
    val default = KeyboardLayouts.letterHint(letter.code, lang, false, topRow)
    val current = KeyboardLayouts.letterHint(letter.code, lang, false, topRow, KiboPrefs.getSwipeUpChoices(this)[letter])
    val labels = options.map { if (it == default) "$it   (default)" else it.toString() }
    android.app.AlertDialog.Builder(this)
        .setTitle("Corner character for $letter")
        .setSingleChoiceItems(labels.toTypedArray(), options.indexOf(current ?: ' ')) { dialog, which ->
            val picked = options[which]
            KiboPrefs.setSwipeUpChoice(this, letter, picked.takeIf { it != default })
            dialog.dismiss()
            if (backToList) showSwipeUpCharsDialog()
        }
        .setNegativeButton(if (backToList) "Back" else "Cancel") { _, _ -> if (backToList) showSwipeUpCharsDialog() }
        .showStyled()
}

/** A letter tapped in a preview: its picker, while the corner shows it or a swipe up types it. */
internal fun SettingsActivity.pickCornerCharFromPreview(letter: Char) {
    if (!KiboPrefs.isKeyHintsEnabled(this) && !KiboPrefs.isSwipeUpAlternateEnabled(this)) {
        showNotice("Turn on key hints or swipe up for the corner character to pick one.", NoticeTone.INFO)
        return
    }
    // The preview sits on other cards too, so it must not get round the Appearance lock.
    if (KiboPrefs.isGroupLocked(this, KiboPrefs.SettingsGroup.APPEARANCE)) {
        showNotice("Unlock Appearance & Theme to change corner characters.", NoticeTone.INFO)
        return
    }
    val lang = KiboPrefs.getActiveLanguage(this)
    val topRow = KiboPrefs.getLetterRows(this, lang).first()
    if (KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).isNullOrEmpty()) {
        showNotice("$letter has no other characters to pick from.", NoticeTone.INFO)
        return
    }
    showSwipeUpCharPicker(letter, lang, topRow, backToList = false)
}
