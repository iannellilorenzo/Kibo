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
        initialMode = KiboPrefs.THEME_MODE.get(this)
    ) { selectedMode ->
        KiboPrefs.THEME_MODE.set(this, selectedMode)
        themeDependentRefreshers.forEach { it() }
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(createBoolSettingSwitch(
        title = getString(R.string.amoled_settings),
        subtitle = getString(R.string.amoled_settings_desc),
        setting = KiboPrefs.SETTINGS_AMOLED
    ) {
        // Every color on screen was resolved under the old theme.
        recreate()
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(createBoolSettingSwitch(
        title = getString(R.string.key_borders),
        subtitle = getString(R.string.key_borders_desc),
        setting = KiboPrefs.KEY_BORDERS
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createBoolSettingSwitch(
        title = getString(R.string.key_press_preview),
        subtitle = getString(R.string.key_press_preview_desc),
        setting = KiboPrefs.KEY_PREVIEW
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createBoolSettingSwitch(
        title = getString(R.string.animations),
        subtitle = getString(R.string.animations_desc),
        setting = KiboPrefs.ANIMATIONS
    ))
    // Picking a corner character only matters while the corner shows it or a swipe up types it.
    val cornerCharsGroup = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(divider())
        addView(createTapRow(getString(R.string.corner_characters), ::swipeUpCharsSummary, ::showSwipeUpCharsDialog))
    }
    fun updateCornerCharsGroup() {
        val used = KiboPrefs.KEY_HINTS.get(this) || KiboPrefs.SWIPE_UP_ALTERNATE.get(this)
        val visibility = if (used) View.VISIBLE else View.GONE
        // A search hiding the row restores its old visibility when cleared, so update that instead.
        if (cornerCharsGroup in pages.hiddenBySearch) {
            pages.hiddenBySearch[cornerCharsGroup] = visibility
        } else {
            cornerCharsGroup.visibility = visibility
        }
    }
    updateCornerCharsGroup()
    appearanceBody.addView(divider())
    appearanceBody.addView(createBoolSettingSwitch(
        title = getString(R.string.key_hints),
        subtitle = getString(R.string.key_hints_desc),
        setting = KiboPrefs.KEY_HINTS
    ) {
        updateCornerCharsGroup()
    })
    val swipeUpPreviewRow = createBoolSettingSwitch(
        title = getString(R.string.swipe_up_preview),
        subtitle = getString(R.string.swipe_up_preview_desc),
        setting = KiboPrefs.SWIPE_UP_PREVIEW
    )
    appearanceBody.addView(divider())
    appearanceBody.addView(createBoolSettingSwitch(
        title = getString(R.string.swipe_up_corner_char),
        subtitle = getString(R.string.swipe_up_corner_char_desc),
        setting = KiboPrefs.SWIPE_UP_ALTERNATE
    ) { checked ->
        setViewTreeEnabled(swipeUpPreviewRow, checked)
        updateCornerCharsGroup()
    })
    appearanceBody.addView(divider())
    appearanceBody.addView(swipeUpPreviewRow)
    appearanceBody.addView(cornerCharsGroup)
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        getString(R.string.key_corner_radius), getString(R.string.key_corner_radius_desc), KiboPrefs.KEY_CORNER_RADIUS_DP, "dp"
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        getString(R.string.key_spacing), getString(R.string.key_spacing_desc), KiboPrefs.KEY_GAP_DP, "dp"
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        getString(R.string.key_label_size), getString(R.string.key_label_size_desc), KiboPrefs.KEY_LABEL_SCALE_PCT, "%"
    ))
    appearanceBody.addView(divider())
    appearanceBody.addView(createIntSettingSlider(
        getString(R.string.glide_trail_width), getString(R.string.glide_trail_width_desc), KiboPrefs.GLIDE_TRAIL_WIDTH_PCT, "%"
    ))

    return createLockableGroupCard(
        title = R.string.page_appearance,
        icon = R.drawable.ic_set_palette,
        summary = R.string.page_appearance_summary,
        body = appearanceBody,
        group = KiboPrefs.SettingsGroup.APPEARANCE,
        withPreview = true
    ) { locked ->
        // Unlocking enables the whole card: the preview still depends on swipe up being on.
        if (!locked) setViewTreeEnabled(swipeUpPreviewRow, KiboPrefs.SWIPE_UP_ALTERNATE.get(this))
    }
}

private fun SettingsActivity.createThemeSelectorRow(
    initialMode: Int,
    onThemeSelected: (Int) -> Unit
): LinearLayout {
    var current = initialMode
    val options = listOf(
        KiboPrefs.THEME_DYNAMIC to getString(R.string.dynamic),
        KiboPrefs.THEME_DARK to getString(R.string.dark),
        KiboPrefs.THEME_AMOLED to "AMOLED",
        KiboPrefs.THEME_LIGHT to getString(R.string.light)
    )
    val buttons = ArrayList<Button>(options.size)

    val wrapper = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    wrapper.addView(TextView(this).apply {
        text = getString(R.string.color_theme)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
    })

    wrapper.addView(TextView(this).apply {
        text = getString(R.string.color_theme_desc)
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
internal fun SettingsActivity.createTapRow(title: String, subtitle: () -> String, onClick: () -> Unit): LinearLayout {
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
    }.also { settingRowRefreshers.add { summary.text = subtitle() } }
}

private fun SettingsActivity.swipeUpCharsSummary(): String = when (val picked = KiboPrefs.getSwipeUpChoices(this).size) {
    0 -> getString(R.string.corner_characters_desc)
    else -> resources.getQuantityString(R.plurals.picked_corner_chars, picked, picked)
}

// Candidates come from the active language and layout; a pick they stop offering is skipped, not lost.
private fun SettingsActivity.showSwipeUpCharsDialog() {
    val lang = KiboPrefs.getActiveLanguage(this)
    val rows = CustomLayouts.letterRows(this, lang)
    val topRow = rows.first()
    val choices = KiboPrefs.getSwipeUpChoices(this)
    val letters = rows.joinToString("").filter {
        !KeyboardLayouts.letterAlternates(it.code, lang, false, topRow).isNullOrEmpty()
    }
    val labels = letters.map { ch ->
        val hint = KeyboardLayouts.letterHint(ch.code, lang, false, topRow, choices[ch])
        "$ch   →   " + if (hint == choices[ch]) getString(R.string.corner_char_picked, hint.toString()) else hint
    }
    val builder = android.app.AlertDialog.Builder(this)
        .setTitle(getString(R.string.corner_characters))
        .setItems(labels.toTypedArray()) { _, which -> showSwipeUpCharPicker(letters[which], lang, topRow, backToList = true) }
        .setNegativeButton(getString(R.string.done), null)
    if (choices.isNotEmpty()) {
        builder.setNeutralButton(getString(R.string.reset_all)) { _, _ -> KiboPrefs.clearSwipeUpChoices(this) }
    }
    builder.showStyled()
}

private fun SettingsActivity.showSwipeUpCharPicker(letter: Char, lang: String, topRow: String, backToList: Boolean) {
    val options = KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).orEmpty()
    val default = KeyboardLayouts.letterHint(letter.code, lang, false, topRow)
    val current = KeyboardLayouts.letterHint(letter.code, lang, false, topRow, KiboPrefs.getSwipeUpChoices(this)[letter])
    val labels = options.map { if (it == default) getString(R.string.corner_char_default, it.toString()) else it.toString() }
    android.app.AlertDialog.Builder(this)
        .setTitle(getString(R.string.corner_char_for, letter.toString()))
        .setSingleChoiceItems(labels.toTypedArray(), options.indexOf(current ?: ' ')) { dialog, which ->
            val picked = options[which]
            KiboPrefs.setSwipeUpChoice(this, letter, picked.takeIf { it != default })
            dialog.dismiss()
            if (backToList) showSwipeUpCharsDialog()
        }
        .setNegativeButton(getString(if (backToList) R.string.back else R.string.cancel)) { _, _ -> if (backToList) showSwipeUpCharsDialog() }
        .showStyled()
}

/** A letter tapped in a preview: its picker, while the corner shows it or a swipe up types it. */
internal fun SettingsActivity.pickCornerCharFromPreview(letter: Char) {
    if (!KiboPrefs.KEY_HINTS.get(this) && !KiboPrefs.SWIPE_UP_ALTERNATE.get(this)) {
        showNotice(getString(R.string.corner_char_turn_on_hints), NoticeTone.INFO)
        return
    }
    // The preview sits on other cards too, so it must not get round the Appearance lock.
    if (KiboPrefs.isGroupLocked(this, KiboPrefs.SettingsGroup.APPEARANCE)) {
        showNotice(getString(R.string.corner_char_locked), NoticeTone.INFO)
        return
    }
    val lang = KiboPrefs.getActiveLanguage(this)
    val topRow = CustomLayouts.letterRows(this, lang).first()
    if (KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).isNullOrEmpty()) {
        showNotice(getString(R.string.corner_char_none, letter.toString()), NoticeTone.INFO)
        return
    }
    showSwipeUpCharPicker(letter, lang, topRow, backToList = false)
}
