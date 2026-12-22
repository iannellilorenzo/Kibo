package com.iannox.kibo

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.view.View
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_SETTINGS

/**
 * Whether a backup carries the personal words, the imported dictionaries and the learned words.
 * The last are what the user wrote day by day, which they may not want in a file they pass around.
 */
internal val DEFAULT_BACKUP_CHOICES get() = booleanArrayOf(true, true, false)

internal fun SettingsActivity.createPreferencesCard(): View {
    val body = verticalBody()
    body.addView(createAppLanguageSection())
    body.addView(divider())
    body.addView(createBoolSettingSwitch(
        title = getString(R.string.incognito),
        subtitle = getString(R.string.incognito_desc),
        setting = KiboPrefs.INCOGNITO
    ))
    body.addView(divider())
    body.addView(createIncognitoAppsRow())
    body.addView(divider())
    body.addView(createBackupSection())
    return createPlainCard(R.string.page_preferences, R.drawable.ic_tb_settings, R.string.page_preferences_summary, body)
}

private fun SettingsActivity.createAppLanguageSection() = verticalBody().apply {
    addView(subsectionTitle(getString(R.string.app_language)))
    addView(subsectionSubtitle(getString(R.string.app_language_desc)))
    addView(createSegmentedSelector(
        // Each language under its own name, so it can be found from any other.
        listOf(
            KiboPrefs.APP_LANGUAGE_SYSTEM to getString(R.string.app_language_system),
            KiboPrefs.APP_LANGUAGE_ENGLISH to "English",
            KiboPrefs.APP_LANGUAGE_ITALIAN to "Italiano"
        ),
        current = { KiboPrefs.APP_LANGUAGE.get(this@createAppLanguageSection) }
    ) { picked ->
        if (picked != KiboPrefs.APP_LANGUAGE.get(this@createAppLanguageSection)) {
            KiboPrefs.APP_LANGUAGE.set(this@createAppLanguageSection, picked)
            recreate()
        }
    })
}

private fun SettingsActivity.createBackupSection(): View {
    val body = verticalBody()
    body.addView(subsectionTitle(getString(R.string.backup_title)))
    body.addView(subsectionSubtitle(
        getString(R.string.backup_desc)
    ))
    body.addView(createActionButton(getString(R.string.export_settings)) {
        val choices = DEFAULT_BACKUP_CHOICES
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.also_include))
            .setMultiChoiceItems(
                arrayOf(
                    getString(R.string.personal_dictionary_and_shortcuts),
                    getString(R.string.imported_dictionaries),
                    getString(R.string.learned_removed_held_words)
                ),
                choices
            ) { _, which, isChecked -> choices[which] = isChecked }
            .setPositiveButton(getString(R.string.choose_file)) { _, _ ->
                backupChoices = choices
                val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "kibo_settings.json")
                }
                @Suppress("DEPRECATION")
                startActivityForResult(picker, REQ_EXPORT_SETTINGS)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    })
    body.addView(createActionButton(getString(R.string.import_settings)) {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // Some file managers report .json as text/plain or octet-stream.
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_IMPORT_SETTINGS)
    })
    return body
}

internal fun SettingsActivity.exportSettingsTo(uri: Uri) {
    val (withWords, withDictionaries, withLearned) = backupChoices.toList()
    inBackground({
        contentResolver.openOutputStream(uri, OVERWRITE)?.use {
            it.write(SettingsBackup.export(this, withWords, withDictionaries, withLearned).toByteArray())
        }
    }) { noticeSaved(it != null, getString(R.string.settings_exported)) }
}

internal fun SettingsActivity.importSettingsFrom(uri: Uri) = inBackground({
    contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?.let { SettingsBackup.import(this, it) }
        // Here and not once done: the keyboard has to follow even if this screen is gone by then.
        ?.also {
            KiboPrefs.syncToRust(this)
            KiboDictionaryLoader.reloadAllAsync(this)
        }
}) { result ->
    if (result == null) {
        showNotice(getString(R.string.not_a_backup), NoticeTone.ERROR, title = getString(R.string.import_failed))
        return@inBackground
    }
    val summary = buildList {
        fun count(id: Int, n: Int) = add(resources.getQuantityString(id, n, n))
        count(R.plurals.settings_count, result.settings)
        if (result.personalWords > 0) count(R.plurals.personal_words_count, result.personalWords)
        if (result.dictionaries > 0) count(R.plurals.dictionaries_count, result.dictionaries)
        if (result.learnedWords > 0) count(R.plurals.learned_words_count, result.learnedWords)
    }.joinToString(", ")
    noticeAfterRecreate = getString(R.string.imported_summary, summary)
    // Every row was built from the old values.
    recreate()
}
