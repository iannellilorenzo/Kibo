package com.iannox.kibo.settings

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.textservice.TextServicesManager
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.ToggleChip
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.chipRow
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages

/** The languages written in, and Android's spell checker for them. */
internal fun SettingsActivity.addLanguageRows(page: LinearLayout) = with(page) {
    addGroup(createLanguagesTogetherSection())
    addGroup(
        switchRow(R.string.language_per_app, R.string.language_per_app_desc, LanguageSettings.LANGUAGE_PER_APP),
        createRememberedLanguagesRow()
    )
    addGroup(createSpellCheckerSection())
}

/** Android has one spell checker, picked on a page of its settings: here is whether it is Kibo's. */
private fun SettingsActivity.createSpellCheckerSection(): View {
    val state = subsectionSubtitle().apply { typeface = MEDIUM_FONT }
    val refresh = {
        val services = getSystemService(TextServicesManager::class.java)
        val inUse = services.isSpellCheckerEnabled && services.currentSpellCheckerInfo?.packageName == packageName
        state.text = getString(if (inUse) R.string.spell_checker_on else R.string.spell_checker_off)
    }
    refresh()
    refreshSpellCheckerState = refresh
    return titledSection(
        R.string.spell_checker, R.string.spell_checker_desc,
        state,
        actionButton(getString(R.string.spell_checker_choose), onClick = ::openSpellCheckerSettings)
    )
}

/** Android has no public way to this page; the page of the keyboards is the closest that has one. */
private fun SettingsActivity.openSpellCheckerSettings() {
    try {
        startActivity(Intent().setClassName("com.android.settings", "com.android.settings.Settings\$SpellCheckersSettingsActivity"))
    } catch (_: RuntimeException) {
        // Missing on this phone, or closed to other apps.
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }
}

/** One chip per language; the keyboard on any of those picked writes in all of them. */
private fun SettingsActivity.createLanguagesTogetherSection(): View {
    val setting = LanguageSettings.LANGUAGES_TOGETHER
    fun createChips(): View {
        val chips = Languages.SUPPORTED.map { lang ->
            val bit = Languages.mask(lang)
            ToggleChip(
                this,
                label = lang,
                description = KeyboardLayouts.spaceLabel(lang),
                isOn = { setting.get(this) and bit != 0 },
                toggle = { setting.set(this, setting.get(this) xor bit) }
            )
        }
        return chipRow(chips, perRow = chips.size)
    }
    fun names(mask: Int) = Languages.SUPPORTED.filter { mask and Languages.mask(it) != 0 }.joinToString(transform = KeyboardLayouts::spaceLabel)
        .ifEmpty { getString(R.string.gesture_nothing) }
    return titledSection(
        R.string.languages_together, R.string.languages_together_desc,
        boundTo(setting, R.string.languages_together, ::names, ::createChips),
        bottomDp = 8
    )
}
