package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.text.format.Formatter
import com.iannox.kibo.EngineSettings
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.SettingsCopy
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.words.KiboDictionaryLoader
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Lists the copies in the folder of the automatic backups: also those of another phone, if the user picked the same. */
internal fun SettingsActivity.askCopyToRestore() = inBackground({ AutoBackup.copies(this) }) { copies ->
    if (copies == null) return@inBackground showNotice(getString(R.string.auto_backup_no_folder), NoticeTone.ERROR, title = getString(R.string.import_failed))
    if (copies.isEmpty()) return@inBackground showNotice(getString(R.string.auto_backup_never))
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.auto_backup_restore))
        .setItems(copies.map(::nameOf).toTypedArray()) { _, i ->
            when (copies[i].kind) {
                BackupKind.SETTINGS -> importSettingsFrom(copies[i].file)
                BackupKind.STICKERS -> importStickersFrom(copies[i].file)
            }
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

private fun SettingsActivity.nameOf(copy: BackupCopy): String {
    val what = if (copy.kind == BackupKind.SETTINGS) R.string.backup_settings else R.string.page_stickers
    return "${dateAndTime(copy.madeAt)}\n${getString(what)}, ${Formatter.formatShortFileSize(this, copy.bytes)}"
}

internal fun SettingsActivity.dateAndTime(millis: Long): String =
    dateAndTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()))

/** In the app's language: DateUtils would use the phone's. */
internal fun SettingsActivity.dateAndTime(time: LocalDateTime): String =
    time.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(resources.configuration.locales[0]))

internal fun SettingsActivity.importSettingsFrom(uri: Uri) = inBackground({
    contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }?.let { file ->
        val locked = BackupLock.of(file)
        if (locked == null) file to null else AutoBackup.open(this, locked) to locked
    }
}) { read ->
    val (backup, locked) = read ?: (null to null)
    if (backup == null && locked != null) askPasswordOf(locked, ::askWhatToImport) else askWhatToImport(backup)
}

/** Only some of it may be wanted: the words of a phone, but not how it looked. */
private fun SettingsActivity.askWhatToImport(backup: String?) = inBackground({ backup?.let(SettingsBackup::partsOf) }) { parts ->
    if (backup == null || parts == null) {
        return@inBackground showNotice(getString(R.string.not_a_backup), NoticeTone.ERROR, title = getString(R.string.import_failed))
    }
    val wanted = parts.toMutableSet()
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.import_what))
        .setMultiChoiceItems(parts.map { getString(it.title) }.toTypedArray(), BooleanArray(parts.size) { true }) { _, i, isWanted ->
            if (isWanted) wanted += parts[i] else wanted -= parts[i]
        }
        .setPositiveButton(getString(R.string.import_now)) { _, _ -> if (wanted.isNotEmpty()) importSettings(backup, wanted) }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

private fun SettingsActivity.importSettings(backup: String, wanted: Set<Part>) = inBackground({
    if (Part.SETTINGS in wanted) {
        AutoBackup.saveBeforeImport(this)
        SettingsCopy.keep(this)
    }
    SettingsBackup.import(this, backup, parts = wanted)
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
    val brought = buildList {
        fun count(id: Int, n: Int) = add(resources.getQuantityString(id, n, n))
        if (Part.SETTINGS in wanted) count(R.plurals.settings_count, result.settings)
        if (result.personalWords > 0) count(R.plurals.personal_words_count, result.personalWords)
        if (result.dictionaries > 0) count(R.plurals.dictionaries_count, result.dictionaries)
        if (result.learnedWords > 0) count(R.plurals.learned_words_count, result.learnedWords)
        if (result.clips > 0) count(R.plurals.pinned_clips_count, result.clips)
        if (result.pictures > 0) count(R.plurals.pictures_count, result.pictures)
        if (result.fonts > 0) count(R.plurals.fonts_count, result.fonts)
    }
    val done = if (brought.isEmpty()) getString(R.string.import_all_here) else getString(R.string.imported_summary, brought.joinToString(", "))
    startAgain(done, canGoBack = Part.SETTINGS in wanted)
}

/** Every row was built from the old values. The notice of what was [done] offers the settings of before, if it [canGoBack] to them. */
internal fun SettingsActivity.startAgain(done: String, canGoBack: Boolean = true) {
    noticeAfterRecreate = done
    offersCopyAfterRecreate = canGoBack && SettingsCopy.madeAt(this) != null
    val icon = AppIcon.toSwitchTo(this)
    if (icon != null) return icon.use(this)
    OwnIcon.follow(this)
    recreate()
}

/** Runs [reset], which puts what is called [title] as Kibo came, with the settings of before kept aside. */
internal fun SettingsActivity.resetAndStartAgain(title: String, reset: () -> Unit) {
    SettingsCopy.keep(this)
    reset()
    EngineSettings.sync(this)
    startAgain(getString(R.string.changed_cleared, title))
}

internal fun SettingsActivity.goBackToCopy() {
    SettingsCopy.swap(this)
    EngineSettings.sync(this)
    KiboDictionaryLoader.reloadAllAsync(this)
    startAgain(getString(R.string.settings_before_back))
}
