package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.Formatter
import android.text.style.RelativeSizeSpan
import android.view.View
import com.iannox.kibo.EngineSettings
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.SettingsCopy
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.stretched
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
private fun SettingsActivity.askWhatToImport(backup: String?) = inBackground({ backup?.let { SettingsBackup.contentsOf(this, it) } }) { contents ->
    if (backup == null || contents == null) {
        return@inBackground showNotice(getString(R.string.not_a_backup), NoticeTone.ERROR, title = getString(R.string.import_failed))
    }
    val wanted = contents.sizes.keys.toMutableSet()
    val choice = ImportChoice(this, backup)
    val boxes = partBoxes(contents.sizes.keys, wanted)
    fun describe(part: Part) {
        val box = boxes.getValue(part)
        val size = Formatter.formatShortFileSize(this, contents.sizes.getValue(part).toLong())
        val details = (countsOf(contents.counts, part) + listOfNotNull(newsOf(contents, part), leftOutOf(contents, part, choice)) + size).joinToString(", ")
        box.text = SpannableStringBuilder(getString(part.title)).append("\n").append(details, RelativeSizeSpan(0.85f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    boxes.keys.forEach(::describe)
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.import_what))
        .setView(listOfBoxes(boxes.map { (part, box) -> if (hasNews(contents, part)) withNews(box, part) { choice.show(part) { describe(part) } } else box }))
        .setPositiveButton(getString(R.string.import_now)) { _, _ -> if (wanted.isNotEmpty()) importSettings(backup, wanted, choice.leftOut) }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

private fun hasNews(contents: SettingsBackup.Contents, part: Part) = numbersOf(contents.new, part).any { (_, n) -> n > 0 }

/** How many of its things the user left out, null for none. */
private fun SettingsActivity.leftOutOf(contents: SettingsBackup.Contents, part: Part, choice: ImportChoice): String? {
    val ids = choice.leftOut[part].orEmpty()
    // All the templates are left out as one.
    val n = if (part == Part.STICKERS && StickersBackup.TEMPLATES_ID in ids) ids.size - 1 + contents.new.templates else ids.size
    return if (n == 0) null else resources.getQuantityString(R.plurals.import_left_out, n, n)
}

/** The [box] of a [part] with a button that lists what it would bring. */
private fun SettingsActivity.withNews(box: View, part: Part, onSee: () -> Unit) = row {
    addView(box, stretched())
    addView(smallButton(getString(R.string.import_see), onSee).apply {
        contentDescription = getString(R.string.import_see_desc, getString(part.title))
    })
}

/** What there is of a [part], in words: nothing for none, but for the settings. */
private fun SettingsActivity.countsOf(result: SettingsBackup.Result, part: Part): List<String> =
    numbersOf(result, part).filter { (_, n) -> n > 0 || part == Part.SETTINGS }.map { (id, n) -> resources.getQuantityString(id, n, n) }

/** What would come of a [part], next to what is here; null for one with nothing to count. */
private fun SettingsActivity.newsOf(contents: SettingsBackup.Contents, part: Part): String? {
    val all = numbersOf(contents.counts, part).sumOf { (_, n) -> n }
    val new = numbersOf(contents.new, part).sumOf { (_, n) -> n }
    return when {
        part == Part.STICKERS && contents.hasBrokenStickers -> getString(R.string.import_broken)
        part == Part.SETTINGS -> if (new == 0) getString(R.string.import_same) else resources.getQuantityString(R.plurals.import_to_change, new, new)
        all == 0 -> null
        new == 0 -> getString(R.string.import_here)
        new >= all -> getString(R.string.import_all_new)
        else -> resources.getQuantityString(R.plurals.import_to_add, new, new)
    }
}

/** The things in a [part], each with the plural that says how many. */
private fun numbersOf(result: SettingsBackup.Result, part: Part): List<Pair<Int, Int>> = when (part) {
    Part.SETTINGS -> listOf(R.plurals.settings_count to result.settings)
    Part.PERSONAL_WORDS -> listOf(R.plurals.personal_words_count to result.personalWords)
    Part.DICTIONARIES -> listOf(R.plurals.dictionaries_count to result.dictionaries)
    Part.LEARNED -> listOf(R.plurals.learned_words_count to result.learnedWords)
    Part.CLIPS -> listOf(R.plurals.pinned_clips_count to result.clips)
    Part.PICTURES -> listOf(R.plurals.pictures_count to result.pictures)
    Part.FONTS -> listOf(R.plurals.fonts_count to result.fonts)
    Part.STICKERS -> listOf(R.plurals.stickers_count to result.stickers, R.plurals.templates_count to result.templates)
}

private fun SettingsActivity.importSettings(backup: String, wanted: Set<Part>, leftOut: Map<Part, Set<String>>) = inBackground({
    if (Part.SETTINGS in wanted) {
        AutoBackup.saveBeforeImport(this)
        SettingsCopy.keep(this)
    }
    SettingsBackup.import(this, backup, parts = wanted, leftOut = leftOut)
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
    val brought = Part.entries.filter { it in wanted }.flatMap { countsOf(result, it) }
    val done = listOfNotNull(
        if (brought.isNotEmpty()) getString(R.string.imported_summary, brought.joinToString(", ")) else null,
        if (result.templatesLeftOut > 0) getString(R.string.templates_left_out, StickerTemplates.MAX) else null
    ).ifEmpty { listOf(getString(R.string.import_all_here)) }
    startAgain(done.joinToString(". "), canGoBack = Part.SETTINGS in wanted)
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
