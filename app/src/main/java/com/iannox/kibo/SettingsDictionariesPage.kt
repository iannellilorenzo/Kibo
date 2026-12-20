package com.iannox.kibo

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_DICT
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_PERSONAL
import com.iannox.kibo.learning.LearnedWordsActivity

internal fun SettingsActivity.createDictionariesCard(): View {
    val dictionaryBody = verticalBody()
    dictionaryBody.addView(createBoolSettingSwitch(
        title = getString(R.string.built_in_dictionary),
        subtitle = getString(R.string.built_in_dictionary_desc),
        setting = KiboPrefs.BASE_DICT_ENABLED
    ) {
        reloadDictionaries()
    })
    dictionaryBody.addView(divider())

    val dictsBox = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(4))
    }
    importedDictsListContainer = dictsBox
    dictionaryBody.addView(dictsBox)
    refreshImportedDictionariesList()
    markLeftOutAfterLoad()

    dictionaryBody.addView(createActionButton(getString(R.string.import_dictionary)) {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_IMPORT_DICT)
    })
    dictionaryBody.addView(divider())

    // Personal Dictionary Section (Maximum Priority & Exact Case)
    dictionaryBody.addView(subsectionTitle(getString(R.string.personal_dictionary)))
    dictionaryBody.addView(subsectionSubtitle(
        getString(R.string.personal_dictionary_desc)
    ))

    val personalInputRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(8)
        }
    }

    val personalWordInput = EditText(this).apply {
        hint = getString(R.string.word_exact_case)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(uiColor(R.color.key_text))
        setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
        background = roundedBox(uiColor(R.color.kb_background), 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    val personalShortcutInput = EditText(this).apply {
        hint = getString(R.string.shortcut_optional)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(uiColor(R.color.key_text))
        setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
        background = roundedBox(uiColor(R.color.kb_background), 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        }
    }

    val langCheckRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(8)
        }
    }
    val personalLangBoxes = LinkedHashMap<String, CheckBox>()
    for (lang in KiboPrefs.SUPPORTED_LANGUAGES) {
        val cb = CheckBox(this).apply {
            text = lang
            isChecked = true
            setTextColor(uiColor(R.color.key_text))
            buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
            // Equal shares keep all five languages on narrow phones.
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        personalLangBoxes[lang] = cb
        langCheckRow.addView(cb)
    }

    val addPersonalBtn = Button(this).apply {
        text = getString(R.string.add)
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = mediumFont
        setTextColor(uiColor(R.color.key_enter_text))
        background = rippleBackground(22, uiColor(R.color.key_enter_bg))
        stateListAnimator = null
        minWidth = 0
        minHeight = 0
        minimumWidth = 0
        minimumHeight = 0
        setPadding(dp(22), dp(12), dp(22), dp(12))
        setOnClickListener {
            val rawWord = personalWordInput.text?.toString()?.trim().orEmpty()
            if (rawWord.isEmpty()) return@setOnClickListener
            val selectedLangs = personalLangBoxes.filterValues { it.isChecked }.keys.toSet()
            if (selectedLangs.isEmpty()) {
                showNotice(getString(R.string.pick_a_language), NoticeTone.ERROR)
                return@setOnClickListener
            }
            val rawShortcut = personalShortcutInput.text?.toString()?.trim().orEmpty()
            KiboPrefs.addOrUpdatePersonalWord(this@createDictionariesCard, rawWord, selectedLangs, rawShortcut)
            personalWordInput.setText("")
            personalShortcutInput.setText("")
            refreshPersonalWordsList()
            reloadDictionaries()
        }
    }

    dictionaryBody.addView(personalWordInput)
    personalInputRow.addView(personalShortcutInput)
    personalInputRow.addView(addPersonalBtn)
    dictionaryBody.addView(personalInputRow)
    dictionaryBody.addView(langCheckRow)

    val pBox = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(2), 0, dp(6))
    }
    personalWordsListContainer = pBox
    dictionaryBody.addView(pBox)
    refreshPersonalWordsList()

    dictionaryBody.addView(createActionButton(getString(R.string.import_personal_words)) {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_IMPORT_PERSONAL)
    })

    dictionaryBody.addView(createActionButton(getString(R.string.copy_personal_dictionary)) {
        val tsv = KiboPrefs.exportPersonalWordsTsv(this)
        if (tsv.isEmpty()) {
            showNotice(getString(R.string.personal_dictionary_empty))
        } else {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Kibo Personal Dictionary", tsv))
            noticeCopied(getString(R.string.personal_dictionary_copied))
        }
    })
    dictionaryBody.addView(divider())

    dictionaryBody.addView(subsectionTitle(getString(R.string.learned_words)))
    dictionaryBody.addView(subsectionSubtitle(
        getString(R.string.learned_words_desc)
    ))
    learnedWordsButton = createActionButton(getString(R.string.manage_learned_and_removed_words)) {
        startActivity(Intent(this, LearnedWordsActivity::class.java))
    }
    dictionaryBody.addView(learnedWordsButton)
    return createPlainCard(R.string.page_dictionaries, R.drawable.ic_set_book, R.string.page_dictionaries_summary, dictionaryBody)
}

private fun SettingsActivity.reloadDictionaries() {
    KiboDictionaryLoader.reloadAllAsync(this)
    markLeftOutAfterLoad()
}

/** Shows which dictionaries could not be loaded, once that is known. */
private fun SettingsActivity.markLeftOutAfterLoad() {
    val shown = KiboDictionaryLoader.leftOut
    // The rows are only rebuilt for a change: the finger may be on one of their switches.
    afterLoad { if (KiboDictionaryLoader.leftOut != shown) refreshImportedDictionariesList() }
}

private fun SettingsActivity.afterLoad(block: () -> Unit) = KiboDictionaryLoader.runAfterLoad {
    runOnUiThread { if (!isDestroyed) block() }
}

internal fun SettingsActivity.importDictionaryFrom(uri: Uri) = inBackground({
    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
    // A dictionary tagged with every language mixes them up ("pero" in Italian), so the dialog
    // starts from the one it is for.
    Triple(queryFileDisplayName(uri), bytes, KiboPrefs.dictionaryLanguage(this, bytes))
}) { file ->
    if (file == null) {
        showNotice(getString(R.string.dictionary_unreadable), NoticeTone.ERROR, title = getString(R.string.dictionary_import_failed))
        return@inBackground
    }
    val (name, bytes, language) = file
    showLanguageSelectionDialog(getString(R.string.assign_languages, name), setOf(language)) { langs ->
        inBackground({
            KiboPrefs.importDictionaryBytes(this, bytes, name, langs)?.also { reloadDictionaries() }
        }) { imported ->
            if (imported == null) {
                val reason = if (name.endsWith(".dict", ignoreCase = true)) R.string.dictionary_unsupported else R.string.dictionary_unreadable
                showNotice(getString(reason), NoticeTone.ERROR, title = getString(R.string.dictionary_import_failed))
                return@inBackground
            }
            refreshImportedDictionariesList()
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
    }
}

internal fun SettingsActivity.importPersonalWordsFrom(uri: Uri) = inBackground({
    val text = contentResolver.openInputStream(uri)?.use { KiboDictionaryLoader.decodeText(it.readBytes()) }.orEmpty()
    queryFileDisplayName(uri) to text
}) { file ->
    val (name, text) = file ?: ("" to "")
    if (KiboPrefs.parsePersonalWordList(text, KiboPrefs.ALL_LANGUAGES).isEmpty()) {
        showNotice(getString(R.string.no_words_in_file), NoticeTone.ERROR, title = getString(R.string.import_failed))
        return@inBackground
    }
    showLanguageSelectionDialog(getString(R.string.assign_languages, name), KiboPrefs.ALL_LANGUAGES) { langs ->
        inBackground({
            KiboPrefs.importPersonalWords(this, text, langs).also { reloadDictionaries() }
        }) { added ->
            refreshPersonalWordsList()
            val count = added ?: 0
            showNotice(
                getString(R.string.imported_summary, resources.getQuantityString(R.plurals.personal_words_count, count, count)),
                NoticeTone.SUCCESS
            )
        }
    }
}

private fun SettingsActivity.refreshPersonalWordsList() {
    val box = personalWordsListContainer ?: return
    box.removeAllViews()
    val entries = KiboPrefs.getPersonalWords(this)
    if (entries.isEmpty()) {
        box.addView(emptyListLabel(getString(R.string.no_personal_words)))
        return
    }

    for ((i, entry) in entries.withIndex()) {
        val row = groupedRow(i, entries.size)
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@refreshPersonalWordsList).apply {
                text = entry.word
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = mediumFont
                setTextColor(uiColor(R.color.key_text))
            })
            addView(TextView(this@refreshPersonalWordsList).apply {
                val langs = entry.languages.joinToString(" · ")
                text = if (entry.shortcut.isNotEmpty()) getString(R.string.shortcut_and_languages, entry.shortcut, langs) else langs
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(uiColor(R.color.key_text))
                alpha = 0.65f
            })
        })
        row.addView(iconButton(R.drawable.ic_set_close, getString(R.string.delete_item, entry.word)) {
            KiboPrefs.deletePersonalWord(this@refreshPersonalWordsList, entry.id)
            refreshPersonalWordsList()
            reloadDictionaries()
        })
        box.addView(row)
    }
}

internal fun SettingsActivity.refreshImportedDictionariesList() {
    val box = importedDictsListContainer ?: return
    box.removeAllViews()
    val dicts = KiboPrefs.getImportedDictionaries(this)
    if (dicts.isEmpty()) {
        box.addView(emptyListLabel(getString(R.string.no_imported_dictionaries)))
        return
    }

    for ((i, dict) in dicts.withIndex()) {
        val row = groupedRow(i, dicts.size)

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        infoCol.addView(TextView(this).apply {
            text = dict.displayName
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = mediumFont
            setTextColor(uiColor(R.color.key_text))
        })
        val words = resources.getQuantityString(R.plurals.words_count, dict.wordCount, dict.wordCount)
        val notLoaded = dict.fileName in KiboDictionaryLoader.leftOut || (dict.isBinaryDict && dict.wordCount == 0)
        val countLabel = when {
            notLoaded -> getString(R.string.dict_not_loaded)
            !dict.isBinaryDict -> words
            dict.wordCount > 0 -> "$words (.dict)"
            else -> getString(R.string.binary_dict)
        }
        infoCol.addView(TextView(this).apply {
            text = "$countLabel • ${dict.languages.joinToString(" · ")}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(if (notLoaded) errorColor() else uiColor(R.color.key_text))
            alpha = if (notLoaded) 1f else 0.65f
        })
        row.addView(infoCol)

        val langBtn = Button(this).apply {
            text = getString(R.string.lang)
            isAllCaps = false
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = mediumFont
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(16, uiColor(R.color.key_action_bg))
            stateListAnimator = null
            minWidth = 0
            minHeight = 0
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                showLanguageSelectionDialog(getString(R.string.languages_for, dict.displayName), dict.languages) { updated ->
                    KiboPrefs.setImportedDictionaryLanguages(this@refreshImportedDictionariesList, dict.id, updated)
                    refreshImportedDictionariesList()
                    reloadDictionaries()
                }
            }
        }
        row.addView(langBtn)

        row.addView(materialSwitch(dict.enabled) {
            KiboPrefs.toggleImportedDictionary(this@refreshImportedDictionariesList, dict.id)
            reloadDictionaries()
        })

        row.addView(iconButton(R.drawable.ic_set_close, getString(R.string.delete_item, dict.displayName)) {
            KiboPrefs.deleteImportedDictionary(this@refreshImportedDictionariesList, dict.id)
            refreshImportedDictionariesList()
            reloadDictionaries()
        }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4) })

        box.addView(row)
    }
}

internal fun SettingsActivity.showLanguageSelectionDialog(
    title: String,
    initialSelected: Set<String>,
    onConfirm: (Set<String>) -> Unit
) {
    val langs = KiboPrefs.SUPPORTED_LANGUAGES.toTypedArray()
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
