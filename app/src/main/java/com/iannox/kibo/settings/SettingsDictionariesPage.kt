package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_DICT
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWordsActivity
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.emptyListLabel
import com.iannox.kibo.ui.errorColor
import com.iannox.kibo.ui.groupedRow
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.ifStillOpen
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.words.ContactNames
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.ImportedDictionary
import com.iannox.kibo.words.KiboDictionary
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages

internal fun SettingsActivity.createLanguagesCard(): SettingsCard {
    val imported = column { setPadding(0, dp(4), 0, dp(4)) }
    importedDictionaries = imported
    refreshImportedDictionaries()
    markLeftOutAfterLoad()

    // Taken back in Android's settings, the permission has to be asked for again.
    if (LanguageSettings.CONTACT_NAMES.get(this) && !ContactNames.canRead(this)) LanguageSettings.CONTACT_NAMES.set(this, false)

    val learned = actionButton("") {
        startActivity(Intent(this, LearnedWordsActivity::class.java))
    }
    learnedWordsButton = learned
    refreshLearnedCount()

    return plainCard(
        title = R.string.page_dictionaries,
        body = column {
            addHeading(R.string.section_languages)
            addLanguageRows(this)

            addHeading(R.string.section_dictionaries)
            addGroup(switchRow(R.string.built_in_dictionary, R.string.built_in_dictionary_desc, LanguageSettings.BASE_DICT_ENABLED) {
                reloadDictionaries()
            })
            addGroup(
                imported,
                actionButton(getString(R.string.import_dictionary)) { openFile(REQ_IMPORT_DICT) },
                actionButton(getString(R.string.download_dictionary), onClick = ::askDictionaryToDownload),
                subsectionSubtitle(getString(R.string.download_dictionary_desc))
            )

            addHeading(R.string.learned_words_screen)
            addGroup(switchRow(R.string.contact_names, R.string.contact_names_desc, LanguageSettings.CONTACT_NAMES) { on ->
                if (on && !ContactNames.canRead(context)) askForContacts() else reloadDictionaries()
            })
            addGroup(*PersonalWordsSection(this@createLanguagesCard).also { personalWords = it }.rows)
            addGroup(
                rowTitle(getString(R.string.learned_words)),
                subsectionSubtitle(getString(R.string.learned_words_desc)),
                learned
            )
        }
    )
}

internal fun SettingsActivity.refreshLearnedCount() {
    learnedWordsButton?.text = getString(R.string.manage_words_count, LearnedVocabulary.entries(this).size)
}

internal fun SettingsActivity.reloadDictionaries() {
    KiboDictionaryLoader.reloadAllAsync(this)
    markLeftOutAfterLoad()
}

/** Shows which dictionaries could not be loaded, once that is known. */
private fun SettingsActivity.markLeftOutAfterLoad() {
    val shown = KiboDictionaryLoader.leftOut
    // The rows are only rebuilt for a change: the finger may be on one of their switches.
    afterLoad { if (KiboDictionaryLoader.leftOut != shown) refreshImportedDictionaries() }
}

private fun SettingsActivity.afterLoad(block: () -> Unit) = KiboDictionaryLoader.runAfterLoad {
    ifStillOpen(block)
}

/** Kibo has no network: the browser downloads the file, which is then imported like any other. */
private fun SettingsActivity.askDictionaryToDownload() {
    val languages = KiboDictionary.LANGUAGES.toList()
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.download_dictionary))
        .setItems(languages.map(KeyboardLayouts::spaceLabel).toTypedArray()) { _, i ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KiboDictionary.address(languages[i]))))
            } catch (_: ActivityNotFoundException) {
                showNotice(getString(R.string.no_browser), NoticeTone.ERROR)
            }
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

/** A dictionary file the user picked. [isKibo] when it is one of Kibo's own, which knows its [language]. */
private class PickedDictionary(val name: String, val bytes: ByteArray, val language: String, val isKibo: Boolean)

internal fun SettingsActivity.importDictionaryFrom(uri: Uri) = inBackground({
    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
    val kibo = KiboDictionary.read(bytes)
    // A dictionary tagged with every language mixes them up ("pero" in Italian), so the dialog
    // starts from the one it is for.
    if (kibo == null) PickedDictionary(queryFileDisplayName(uri), bytes, ImportedDictionaries.languageOf(this, bytes), isKibo = false)
    else PickedDictionary("Kibo · " + KeyboardLayouts.spaceLabel(kibo.language), bytes, kibo.language, isKibo = true)
}) { file ->
    when {
        file == null -> showNotice(
            getString(R.string.dictionary_unreadable), NoticeTone.ERROR, title = getString(R.string.dictionary_import_failed)
        )
        file.isKibo -> importPicked(file, setOf(file.language))
        else -> showLanguageSelectionDialog(getString(R.string.assign_languages, file.name), setOf(file.language)) { importPicked(file, it) }
    }
}

private fun SettingsActivity.importPicked(file: PickedDictionary, languages: Set<String>) = inBackground({
    ImportedDictionaries.import(this, file.bytes, file.name, languages)?.also { reloadDictionaries() }
}) { imported ->
    if (imported == null) {
        val reason = if (file.name.endsWith(".dict", ignoreCase = true)) R.string.dictionary_unsupported else R.string.dictionary_unreadable
        showNotice(getString(reason), NoticeTone.ERROR, title = getString(R.string.dictionary_import_failed))
        return@inBackground
    }
    refreshImportedDictionaries()
    afterLoad {
        if (imported.fileName in KiboDictionaryLoader.leftOut) {
            showNotice(getString(R.string.dict_not_loaded), NoticeTone.ERROR, title = imported.displayName)
        } else {
            showNotice(
                resources.getQuantityString(R.plurals.dictionary_ready, imported.wordCount, imported.wordCount, imported.displayName),
                NoticeTone.SUCCESS,
                title = getString(R.string.dictionary_imported)
            )
        }
    }
}

internal fun SettingsActivity.refreshImportedDictionaries() {
    val list = importedDictionaries ?: return
    list.removeAllViews()
    val dictionaries = ImportedDictionaries.list(this)
    if (dictionaries.isEmpty()) list.addView(emptyListLabel(getString(R.string.no_imported_dictionaries)))
    for ((i, dictionary) in dictionaries.withIndex()) {
        list.addView(createDictionaryRow(dictionary, i, dictionaries.size))
    }
}

private fun SettingsActivity.createDictionaryRow(
    dictionary: ImportedDictionary,
    position: Int,
    count: Int
) = groupedRow(position, count).apply {
    addView(createDictionarySummary(dictionary))
    if (!dictionary.isKiboDictionary) addView(smallButton(getString(R.string.lang)) {
        showLanguageSelectionDialog(getString(R.string.languages_for, dictionary.displayName), dictionary.languages) { picked ->
            ImportedDictionaries.setLanguages(context, dictionary.id, picked)
            refreshImportedDictionaries()
            reloadDictionaries()
        }
    }.margins { marginEnd = dp(6) })
    addView(materialSwitch(dictionary.enabled) {
        ImportedDictionaries.toggle(context, dictionary.id)
        reloadDictionaries()
    })
    addView(iconButton(R.drawable.ic_set_close, getString(R.string.delete_item, dictionary.displayName)) {
        ImportedDictionaries.delete(context, dictionary.id)
        refreshImportedDictionaries()
        reloadDictionaries()
    }.margins { marginStart = dp(4) })
}

/** Its name, over how many words it holds and for which languages. */
private fun SettingsActivity.createDictionarySummary(dictionary: ImportedDictionary) = column {
    val words = resources.getQuantityString(R.plurals.words_count, dictionary.wordCount, dictionary.wordCount)
    val notLoaded = dictionary.fileName in KiboDictionaryLoader.leftOut ||
        (dictionary.isBinaryDict && dictionary.wordCount == 0)
    val size = when {
        notLoaded -> getString(R.string.dict_not_loaded)
        !dictionary.isBinaryDict -> words
        dictionary.wordCount > 0 -> "$words (.dict)"
        // Not counted yet.
        else -> getString(R.string.binary_dict)
    }
    layoutParams = stretched().apply { marginEnd = dp(8) }
    addView(textView(dictionary.displayName, 15f, MEDIUM_FONT))
    addView(textView(
        "$size • ${dictionary.languages.joinToString(" · ")}", 12f,
        color = if (notLoaded) errorColor() else uiColor(R.color.key_text)
    ) { alpha = if (notLoaded) 1f else 0.65f })
}

internal fun SettingsActivity.showLanguageSelectionDialog(
    title: String,
    initialSelected: Set<String>,
    onConfirm: (Set<String>) -> Unit
) {
    val langs = Languages.SUPPORTED.toTypedArray()
    val checked = BooleanArray(langs.size) { idx -> langs[idx] in initialSelected }
    lateinit var dialog: AlertDialog
    // Apply waits for a language instead of failing after the dialog is gone.
    fun syncApply() {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = checked.any { it }
    }
    dialog = AlertDialog.Builder(this)
        .setTitle(title)
        .setMultiChoiceItems(langs, checked) { _, which, isChecked ->
            checked[which] = isChecked
            syncApply()
        }
        .setPositiveButton(getString(R.string.apply)) { _, _ ->
            onConfirm(langs.indices.filter { checked[it] }.map { langs[it] }.toSet())
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
    syncApply()
}
