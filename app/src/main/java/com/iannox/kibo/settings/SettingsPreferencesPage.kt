package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.view.View
import com.iannox.kibo.EngineSettings
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_SETTINGS
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.segmentedSelector
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.words.KiboDictionaryLoader

/**
 * Whether a backup carries the personal words, the imported dictionaries, the learned words and pinned clips.
 * The last two are what the user wrote or keeps, which they may not want in a file they pass around.
 */
internal val DEFAULT_BACKUP_CHOICES get() = booleanArrayOf(true, true, false, false)

/** The names of those choices. */
internal val BACKUP_PARTS = listOf(
    R.string.personal_dictionary_and_shortcuts, R.string.imported_dictionaries, R.string.learned_removed_held_words, R.string.backup_clips
)

internal fun SettingsActivity.createPreferencesCard(): View = plainCard(
    key = "PREFERENCES",
    title = R.string.page_preferences,
    icon = R.drawable.ic_tb_settings,
    summary = R.string.page_preferences_summary,
    body = column {
        addGroup(createAppLanguageSection())
        addGroup(switchRow(R.string.amoled_settings, R.string.amoled_settings_desc, ScreenSettings.SETTINGS_AMOLED) {
            // Every color on screen was resolved under the old theme.
            recreate()
        })

        addGroup(switchRow(R.string.recent_pages, R.string.recent_pages_desc, ScreenSettings.RECENT_PAGES) { pages.refreshRecent() })

        addHeading(R.string.section_privacy)
        addGroup(switchRow(R.string.incognito, R.string.incognito_desc, Incognito.ON))
        addGroup(createIncognitoAppsRow())

        addHeading(R.string.backup_title)
        addGroup(createBackupSection(), switchRow(R.string.backup_locked, getString(R.string.backup_locked_desc), BackupSettings.BACKUP_LOCKED, store = ::lockBackups))
        addGroup(*createAutoBackupRows())
        addGroup(tapRow(R.string.sticker_backup, { getString(R.string.sticker_backup_elsewhere) }) { pages.open(R.string.page_stickers) })
    }
)

private fun SettingsActivity.createAppLanguageSection() = titledSection(
    R.string.app_language, R.string.app_language_desc,
    segmentedSelector(
        ScreenSettings.APP_LANGUAGE,
        // Each language under its own name, so it can be found from any other.
        listOf(
            ScreenSettings.APP_LANGUAGE_SYSTEM to getString(R.string.app_language_system),
            ScreenSettings.APP_LANGUAGE_ENGLISH to "English",
            ScreenSettings.APP_LANGUAGE_ITALIAN to "Italiano"
        ),
        onPick = ::recreate
    ),
    topDp = 0
)

private fun SettingsActivity.createBackupSection() = titledSection(
    R.string.backup_settings, R.string.backup_desc,
    actionButton(getString(R.string.export_settings), onClick = ::askWhatToExport),
    actionButton(getString(R.string.import_settings)) { openFile(REQ_IMPORT_SETTINGS) },
    topDp = 0
)

private fun SettingsActivity.askWhatToExport() {
    val choices = DEFAULT_BACKUP_CHOICES
    // Those chosen the last time are the ones to go again.
    choices[3] = ClipboardHistory.entries(this).any { it.pinned && it.inBackup }
    val isLocked = BackupSettings.BACKUP_LOCKED.get(this)
    askWhatToInclude(choices, if (isLocked) R.string.enter_next else R.string.choose_file) {
        backupChoices = it
        fun chooseFile() = createFile("kibo_settings.json", "application/json", REQ_EXPORT_SETTINGS)
        if (isLocked) askNewPassword(R.string.choose_file) { password ->
            backupPassword = password
            chooseFile()
        } else chooseFile()
    }
}

/** Asks what goes with the settings, starting from [choices], and which pinned clips; [confirm] says what comes after. */
internal fun SettingsActivity.askWhatToInclude(choices: BooleanArray, confirm: Int, onChosen: (BooleanArray) -> Unit) {
    val pinned = ClipboardHistory.entries(this).filter { it.pinned }
    val names = BACKUP_PARTS.map(::getString)
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.also_include))
        .setMultiChoiceItems((if (pinned.isEmpty()) names.dropLast(1) else names).toTypedArray(), choices) { _, which, isChecked -> choices[which] = isChecked }
        .setPositiveButton(getString(R.string.enter_next)) { _, _ ->
            if (choices[3] && pinned.isNotEmpty()) askClipsToExport(pinned, confirm) { onChosen(choices) } else onChosen(choices)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

internal fun SettingsActivity.exportSettingsTo(uri: Uri) {
    if (!BackupSettings.BACKUP_LOCKED.get(this)) return writeBackup(uri, null)
    // Gone if the screen was rebuilt behind the file picker: better asked again than written on the disk.
    val password = backupPassword ?: return askNewPassword(R.string.export_settings) { writeBackup(uri, it) }
    backupPassword = null
    writeBackup(uri, password)
}

private fun SettingsActivity.writeBackup(uri: Uri, password: String?) {
    val (withWords, withDictionaries, withLearned, withClips) = backupChoices.toList()
    inBackground({
        val backup = SettingsBackup.export(this, withWords, withDictionaries, withLearned, withClips)
        val written = if (password == null) backup else BackupLock.lock(backup, BackupLock.Key.of(password))
        contentResolver.openOutputStream(uri, OVERWRITE)?.use { it.write(written.toByteArray()) }
    }) { noticeSaved(it != null, getString(R.string.settings_exported)) }
}

internal fun SettingsActivity.importSettingsFrom(uri: Uri) = inBackground({
    contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }?.let { it to BackupLock.of(it) }
}) { read ->
    val locked = read?.second
    if (locked == null) importSettings(read?.first) else askPasswordOf(locked, ::importSettings)
}

private fun SettingsActivity.importSettings(backup: String?) = inBackground({
    backup?.let { SettingsBackup.import(this, it) }
        // Here and not once done: the keyboard has to follow even if this screen is gone by then.
        ?.also {
            EngineSettings.sync(this)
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
        if (result.clips > 0) count(R.plurals.pinned_clips_count, result.clips)
    }.joinToString(", ")
    noticeAfterRecreate = getString(R.string.imported_summary, summary)
    // Every row was built from the old values.
    recreate()
}
