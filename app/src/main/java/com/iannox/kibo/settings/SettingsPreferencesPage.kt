package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.view.View
import com.iannox.kibo.EngineSettings
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_STICKERS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_STICKERS
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.segmentedSelector
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.writing.isEmpty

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
        addGroup(switchRow(R.string.incognito, R.string.incognito_desc, Incognito.ON))
        addGroup(createIncognitoAppsRow())
        addGroup(createBackupSection())
        addGroup(createStickerBackupSection())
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
    R.string.backup_title, R.string.backup_desc,
    actionButton(getString(R.string.export_settings), onClick = ::askWhatToExport),
    actionButton(getString(R.string.import_settings)) { openFile(REQ_IMPORT_SETTINGS) },
    topDp = 0
)

private fun SettingsActivity.createStickerBackupSection() = titledSection(
    R.string.sticker_backup, R.string.sticker_backup_desc,
    actionButton(getString(R.string.export_stickers)) {
        when {
            StickerTemplates.all(this).isNotEmpty() -> askStickersToExport()
            Stickers.files(this).isEmpty() -> showNotice(getString(R.string.no_stickers_yet), NoticeTone.INFO)
            else -> createFile(STICKERS_FILE, StickerArchive.MIME, REQ_EXPORT_STICKERS)
        }
    },
    actionButton(getString(R.string.import_stickers), accent = false) { openFile(REQ_IMPORT_STICKERS) },
    topDp = 0
)

private fun SettingsActivity.askStickersToExport() {
    lateinit var photos: View
    val withTemplates = materialSwitch(StickerSettings.BACKUP_TEMPLATES.get(this)) { photos.isVisible = it }
    val withPhotos = materialSwitch(StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(this)) {}
    photos = toggleRow(R.string.backup_template_photos, R.string.backup_template_photos_desc, withPhotos)
    photos.isVisible = withTemplates.isChecked
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.export_stickers))
        .setView(column {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(toggleRow(R.string.backup_templates, R.string.backup_templates_desc, withTemplates))
            addView(photos, fullWidth().apply { topMargin = dp(12) })
        })
        .setPositiveButton(getString(R.string.choose_file)) { _, _ ->
            StickerSettings.BACKUP_TEMPLATES.set(this, withTemplates.isChecked)
            StickerSettings.BACKUP_TEMPLATE_PHOTOS.set(this, withPhotos.isChecked)
            if (!withTemplates.isChecked && Stickers.files(this).isEmpty()) showNotice(getString(R.string.no_stickers_yet), NoticeTone.INFO)
            else createFile(STICKERS_FILE, StickerArchive.MIME, REQ_EXPORT_STICKERS)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

internal fun SettingsActivity.exportStickersTo(uri: Uri) = inBackground({
    // The last ones made come first, also where they are added one by one.
    val templates = if (StickerSettings.BACKUP_TEMPLATES.get(this)) StickerTemplates.all(this).asReversed() else emptyList()
    contentResolver.openOutputStream(uri, OVERWRITE)?.use {
        StickerArchive.write(this, it, templates = templates, withPhotos = StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(this))
    }
}) { noticeSaved(it != null, getString(R.string.stickers_exported)) }

private const val STICKERS_FILE = "kibo_stickers.zip"

internal fun SettingsActivity.importStickersFrom(uri: Uri) = inBackground({
    contentResolver.openInputStream(uri)?.use { StickerArchive.read(this, it) }
}) { result ->
    when {
        result == null || result.isEmpty ->
            showNotice(getString(R.string.no_stickers_in_file), NoticeTone.ERROR, title = getString(R.string.import_failed))
        else -> showNotice(result.tell(this), if (result.addsNothing) NoticeTone.INFO else NoticeTone.SUCCESS)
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
    }.joinToString(", ")
    noticeAfterRecreate = getString(R.string.imported_summary, summary)
    // Every row was built from the old values.
    recreate()
}
