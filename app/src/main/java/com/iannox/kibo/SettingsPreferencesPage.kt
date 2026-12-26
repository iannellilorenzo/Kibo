package com.iannox.kibo

import android.app.AlertDialog
import android.net.Uri
import android.view.View
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_STICKERS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_STICKERS

/**
 * Whether a backup carries the personal words, the imported dictionaries and the learned words.
 * The last are what the user wrote day by day, which they may not want in a file they pass around.
 */
internal val DEFAULT_BACKUP_CHOICES get() = booleanArrayOf(true, true, false)

internal fun SettingsActivity.createPreferencesCard(): View = plainCard(
    title = R.string.page_preferences,
    icon = R.drawable.ic_tb_settings,
    summary = R.string.page_preferences_summary,
    body = column {
        addGroup(createAppLanguageSection())
        addGroup(switchRow(R.string.incognito, R.string.incognito_desc, KiboPrefs.INCOGNITO))
        addGroup(createIncognitoAppsRow())
        addGroup(createBackupSection())
        addGroup(createStickerBackupSection())
    }
)

private fun SettingsActivity.createAppLanguageSection() = titledSection(
    R.string.app_language, R.string.app_language_desc,
    segmentedSelector(
        KiboPrefs.APP_LANGUAGE,
        // Each language under its own name, so it can be found from any other.
        listOf(
            KiboPrefs.APP_LANGUAGE_SYSTEM to getString(R.string.app_language_system),
            KiboPrefs.APP_LANGUAGE_ENGLISH to "English",
            KiboPrefs.APP_LANGUAGE_ITALIAN to "Italiano"
        ),
        onPick = ::recreate
    ),
    topDp = 0
)

private fun SettingsActivity.createBackupSection() = titledSection(
    R.string.backup_title, R.string.backup_desc,
    actionButton(getString(R.string.export_settings), onClick = ::askWhatToExport),
    actionButton(getString(R.string.import_settings)) { openFile(REQ_IMPORT_SETTINGS) },
    topDp = 0
)

private fun SettingsActivity.createStickerBackupSection() = titledSection(
    R.string.sticker_backup, R.string.sticker_backup_desc,
    actionButton(getString(R.string.export_stickers)) {
        if (Stickers.files(this).isEmpty()) showNotice(getString(R.string.no_stickers_yet), NoticeTone.INFO)
        else createFile("kibo_stickers.zip", StickerArchive.MIME, REQ_EXPORT_STICKERS)
    },
    actionButton(getString(R.string.import_stickers), accent = false) { openFile(REQ_IMPORT_STICKERS) },
    topDp = 0
)

internal fun SettingsActivity.exportStickersTo(uri: Uri) = inBackground({
    contentResolver.openOutputStream(uri, OVERWRITE)?.use { StickerArchive.write(this, it) }
}) { noticeSaved(it != null, getString(R.string.stickers_exported)) }

internal fun SettingsActivity.importStickersFrom(uri: Uri) = inBackground({
    contentResolver.openInputStream(uri)?.use { StickerArchive.read(this, it) }
}) { result ->
    when {
        result == null || result.added + result.alreadyHere == 0 ->
            showNotice(getString(R.string.no_stickers_in_file), NoticeTone.ERROR, title = getString(R.string.import_failed))
        result.added == 0 -> showNotice(getString(R.string.stickers_all_here), NoticeTone.INFO)
        else -> showNotice(resources.getQuantityString(R.plurals.stickers_imported, result.added, result.added), NoticeTone.SUCCESS)
    }
}

private fun SettingsActivity.askWhatToExport() {
    val choices = DEFAULT_BACKUP_CHOICES
    val names = arrayOf(
        getString(R.string.personal_dictionary_and_shortcuts),
        getString(R.string.imported_dictionaries),
        getString(R.string.learned_removed_held_words)
    )
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.also_include))
        .setMultiChoiceItems(names, choices) { _, which, isChecked -> choices[which] = isChecked }
        .setPositiveButton(getString(R.string.choose_file)) { _, _ ->
            backupChoices = choices
            createFile("kibo_settings.json", "application/json", REQ_EXPORT_SETTINGS)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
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
            OwnThemes.dropUnusedPhotos(this)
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
