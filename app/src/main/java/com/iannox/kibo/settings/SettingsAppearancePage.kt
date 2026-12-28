package com.iannox.kibo.settings

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.divider
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.words.LanguageSettings

internal fun SettingsActivity.createAppearanceCard(): View {
    val swipeUpPreview = switchRow(R.string.swipe_up_preview, R.string.swipe_up_preview_desc, KeyboardSettings.SWIPE_UP_PREVIEW)
    val themes = ThemeSection(this).also { themeSection = it }
    return lockableCard(
        title = R.string.page_appearance,
        icon = R.drawable.ic_set_palette,
        summary = R.string.page_appearance_summary,
        body = column {
            addGroup(ThemeTurnsSection(this@createAppearanceCard) { themes.show(null) }.view)
            addGroup(themes.view)
            addGroup(createAppThemesRow())
            addGroup(KeyLightSection(this@createAppearanceCard).view)
            addGroup(KeyEffectSection(this@createAppearanceCard).view)
            addGroup(FontSection(this@createAppearanceCard).also { fontSection = it }.view)
            addGroup(switchRow(R.string.amoled_settings, R.string.amoled_settings_desc, ScreenSettings.SETTINGS_AMOLED) {
                // Every color on screen was resolved under the old theme.
                recreate()
            })
            addKeyRows(this, swipeUpPreview)
        },
        group = SettingsGroup.APPEARANCE,
        withPreview = true,
        refreshRows = { swipeUpPreview.setTreeEnabled(KeyboardSettings.SWIPE_UP_ALTERNATE.get(this)) }
    )
}

/** How the keys look. */
private fun SettingsActivity.addKeyRows(page: LinearLayout, swipeUpPreview: View) = with(page) {
    val cornerChars = createCornerCharsRow()
    addGroup(switchRow(R.string.key_borders, R.string.key_borders_desc, KeyboardSettings.KEY_BORDERS))
    addGroup(switchRow(R.string.key_press_preview, R.string.key_press_preview_desc, KeyboardSettings.KEY_PREVIEW))
    addGroup(switchRow(R.string.animations, R.string.animations_desc, KeyboardSettings.ANIMATIONS))
    addGroup(switchRow(R.string.key_hints, R.string.key_hints_desc, KeyboardSettings.KEY_HINTS) { showIfUsed(cornerChars) })
    addGroup(switchRow(R.string.swipe_up_corner_char, R.string.swipe_up_corner_char_desc, KeyboardSettings.SWIPE_UP_ALTERNATE) { on ->
        swipeUpPreview.setTreeEnabled(on)
        showIfUsed(cornerChars)
    })
    addGroup(swipeUpPreview, cornerChars)
    addGroup(sliderRow(R.string.key_corner_radius, R.string.key_corner_radius_desc, KeyboardSettings.KEY_CORNER_RADIUS_DP, "dp"))
    addGroup(sliderRow(R.string.key_spacing, R.string.key_spacing_desc, KeyboardSettings.KEY_GAP_DP, "dp"))
    addGroup(sliderRow(R.string.key_label_size, R.string.key_label_size_desc, KeyboardSettings.KEY_LABEL_SCALE_PCT, "%"))
    addGroup(sliderRow(R.string.glide_trail_width, R.string.glide_trail_width_desc, GlideSettings.GLIDE_TRAIL_WIDTH_PCT, "%"))
}

private fun SettingsActivity.createCornerCharsRow() = column {
    // Its line goes with it.
    addView(divider())
    addView(tapRow(R.string.corner_characters, ::swipeUpCharsSummary, ::showSwipeUpCharsDialog))
}.also(::showIfUsed)

/** Picking a corner character only matters while the corner shows it or a swipe up types it. */
private fun SettingsActivity.showIfUsed(cornerChars: View) {
    val visibility = if (cornerCharsUsed()) View.VISIBLE else View.GONE
    // A search hiding the row restores its old visibility when cleared, so update that instead.
    if (cornerChars in pages.hiddenBySearch) pages.hiddenBySearch[cornerChars] = visibility
    else cornerChars.visibility = visibility
}

/** Whether a key's corner shows its character or a swipe up types it. */
private fun SettingsActivity.cornerCharsUsed() = KeyboardSettings.KEY_HINTS.get(this) || KeyboardSettings.SWIPE_UP_ALTERNATE.get(this)

private fun SettingsActivity.swipeUpCharsSummary(): String = when (val picked = KeyboardSettings.getSwipeUpChoices(this).size) {
    0 -> getString(R.string.corner_characters_desc)
    else -> resources.getQuantityString(R.plurals.picked_corner_chars, picked, picked)
}

// Candidates come from the active language and layout; a pick they stop offering is skipped, not lost.
private fun SettingsActivity.showSwipeUpCharsDialog() {
    val lang = LanguageSettings.getActiveLanguage(this)
    val rows = CustomLayouts.letterRows(this, lang)
    val topRow = rows.first()
    val choices = KeyboardSettings.getSwipeUpChoices(this)
    val letters = rows.joinToString("").filter {
        !KeyboardLayouts.letterAlternates(it.code, lang, false, topRow).isNullOrEmpty()
    }
    val labels = letters.map { ch ->
        val hint = KeyboardLayouts.letterHint(ch.code, lang, false, topRow, choices[ch])
        "$ch   →   " + if (hint == choices[ch]) getString(R.string.corner_char_picked, hint.toString()) else hint
    }
    val builder = AlertDialog.Builder(this)
        .setTitle(getString(R.string.corner_characters))
        .setItems(labels.toTypedArray()) { _, which -> showSwipeUpCharPicker(letters[which], lang, topRow, backToList = true) }
        .setNegativeButton(getString(R.string.done), null)
    if (choices.isNotEmpty()) {
        builder.setNeutralButton(getString(R.string.reset_all)) { _, _ -> KeyboardSettings.clearSwipeUpChoices(this) }
    }
    builder.showStyled()
}

private fun SettingsActivity.showSwipeUpCharPicker(letter: Char, lang: String, topRow: String, backToList: Boolean) {
    val options = KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).orEmpty()
    val default = KeyboardLayouts.letterHint(letter.code, lang, false, topRow)
    val current = KeyboardLayouts.letterHint(letter.code, lang, false, topRow, KeyboardSettings.getSwipeUpChoices(this)[letter])
    val labels = options.map { if (it == default) getString(R.string.corner_char_default, it.toString()) else it.toString() }
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.corner_char_for, letter.toString()))
        .setSingleChoiceItems(labels.toTypedArray(), options.indexOf(current ?: ' ')) { dialog, which ->
            val picked = options[which]
            KeyboardSettings.setSwipeUpChoice(this, letter, picked.takeIf { it != default })
            dialog.dismiss()
            if (backToList) showSwipeUpCharsDialog()
        }
        .setNegativeButton(getString(if (backToList) R.string.back else R.string.cancel)) { _, _ -> if (backToList) showSwipeUpCharsDialog() }
        .showStyled()
}

/** A letter tapped in a preview: its picker, while the corner shows it or a swipe up types it. */
internal fun SettingsActivity.pickCornerCharFromPreview(letter: Char) {
    if (!cornerCharsUsed()) {
        showNotice(getString(R.string.corner_char_turn_on_hints), NoticeTone.INFO)
        return
    }
    // The preview sits on other cards too, so it must not get round the Appearance lock.
    if (SettingsGroup.APPEARANCE.isLocked(this)) {
        showNotice(getString(R.string.corner_char_locked), NoticeTone.INFO)
        return
    }
    val lang = LanguageSettings.getActiveLanguage(this)
    val topRow = CustomLayouts.letterRows(this, lang).first()
    if (KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).isNullOrEmpty()) {
        showNotice(getString(R.string.corner_char_none, letter.toString()), NoticeTone.INFO)
        return
    }
    showSwipeUpCharPicker(letter, lang, topRow, backToList = false)
}
