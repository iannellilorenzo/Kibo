package com.iannox.kibo

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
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
    dictionaryBody.addView(createSwitchRow(
        title = "Built-in IT + EN dictionary",
        subtitle = "Use Kibo's bundled core vocabulary alongside imported dictionaries",
        initialValue = KiboPrefs.isBaseDictionaryEnabled(this)
    ) { checked ->
        KiboPrefs.setBaseDictionaryEnabled(this, checked)
        KiboDictionaryLoader.reloadAllAsync(this)
    })
    dictionaryBody.addView(divider())

    val dictsBox = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(4))
    }
    importedDictsListContainer = dictsBox
    dictionaryBody.addView(dictsBox)
    refreshImportedDictionariesList()

    dictionaryBody.addView(createActionButton("+ Import dictionary (.dict / .txt / .tsv)") {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_IMPORT_DICT)
    })
    dictionaryBody.addView(divider())

    // Personal Dictionary Section (Maximum Priority & Exact Case)
    dictionaryBody.addView(subsectionTitle("Personal dictionary (highest priority)"))
    dictionaryBody.addView(subsectionSubtitle(
        "Exact-case words (e.g. 'Something') that override standard dictionaries for selected languages"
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
        hint = "Word, exact case"
        isSingleLine = true
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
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
        hint = "Shortcut (optional)"
        isSingleLine = true
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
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
        text = "Add"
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
                showNotice("Pick at least one language for the word.", NoticeTone.ERROR)
                return@setOnClickListener
            }
            val rawShortcut = personalShortcutInput.text?.toString()?.trim().orEmpty()
            KiboPrefs.addOrUpdatePersonalWord(this@createDictionariesCard, rawWord, selectedLangs, rawShortcut)
            personalWordInput.setText("")
            personalShortcutInput.setText("")
            refreshPersonalWordsList()
            KiboDictionaryLoader.reloadAllAsync(this@createDictionariesCard)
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

    dictionaryBody.addView(createActionButton("+ Import personal word list (.txt / .tsv)") {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_IMPORT_PERSONAL)
    })

    dictionaryBody.addView(createActionButton("Copy personal dictionary as Gboard TSV") {
        val tsv = KiboPrefs.exportPersonalWordsTsv(this)
        if (tsv.isEmpty()) {
            showNotice("Your personal dictionary is empty: there is nothing to copy yet.")
        } else {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Kibo Personal Dictionary", tsv))
            noticeCopied("Personal dictionary copied as TSV")
        }
    })
    dictionaryBody.addView(divider())

    dictionaryBody.addView(subsectionTitle("Learned words"))
    dictionaryBody.addView(subsectionSubtitle(
        "Search and forget the words Kibo learned from your typing. Drag a suggestion on the keyboard up, or long-press it, to stop seeing it"
    ))
    learnedWordsButton = createActionButton("Manage learned and removed words") {
        startActivity(Intent(this, LearnedWordsActivity::class.java))
    }
    dictionaryBody.addView(learnedWordsButton)
    return createPlainCard("Dictionaries", R.drawable.ic_set_book, "Imported, personal and learned words", dictionaryBody)
}

private fun SettingsActivity.refreshPersonalWordsList() {
    val box = personalWordsListContainer ?: return
    box.removeAllViews()
    val entries = KiboPrefs.getPersonalWords(this)
    if (entries.isEmpty()) {
        box.addView(emptyListLabel("No personal words saved yet"))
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
                text = if (entry.shortcut.isNotEmpty()) "Shortcut “${entry.shortcut}” • $langs" else langs
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(uiColor(R.color.key_text))
                alpha = 0.65f
            })
        })
        row.addView(iconButton(R.drawable.ic_set_close, "Delete ${entry.word}") {
            KiboPrefs.deletePersonalWord(this@refreshPersonalWordsList, entry.id)
            refreshPersonalWordsList()
            KiboDictionaryLoader.reloadAllAsync(this@refreshPersonalWordsList)
        })
        box.addView(row)
    }
}

internal fun SettingsActivity.refreshImportedDictionariesList() {
    val box = importedDictsListContainer ?: return
    box.removeAllViews()
    val dicts = KiboPrefs.getImportedDictionaries(this)
    if (dicts.isEmpty()) {
        box.addView(emptyListLabel("No external dictionaries imported yet"))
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
        val countLabel = when {
            !dict.isBinaryDict -> "${dict.wordCount} words"
            dict.wordCount > 0 -> "${dict.wordCount} words (.dict)"
            dict.wordCount == 0 -> "Unreadable .dict, not loaded"
            else -> "Binary .dict"
        }
        infoCol.addView(TextView(this).apply {
            text = "$countLabel • ${dict.languages.joinToString(" · ")}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.65f
        })
        row.addView(infoCol)

        val langBtn = Button(this).apply {
            text = "Lang"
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
                showLanguageSelectionDialog("Languages for ${dict.displayName}", dict.languages) { updated ->
                    KiboPrefs.setImportedDictionaryLanguages(this@refreshImportedDictionariesList, dict.id, updated)
                    refreshImportedDictionariesList()
                    KiboDictionaryLoader.reloadAllAsync(this@refreshImportedDictionariesList)
                }
            }
        }
        row.addView(langBtn)

        row.addView(materialSwitch(dict.enabled) {
            KiboPrefs.toggleImportedDictionary(this@refreshImportedDictionariesList, dict.id)
            KiboDictionaryLoader.reloadAllAsync(this@refreshImportedDictionariesList)
        })

        row.addView(iconButton(R.drawable.ic_set_close, "Delete ${dict.displayName}") {
            KiboPrefs.deleteImportedDictionary(this@refreshImportedDictionariesList, dict.id)
            refreshImportedDictionariesList()
            KiboDictionaryLoader.reloadAllAsync(this@refreshImportedDictionariesList)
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
    lateinit var dialog: android.app.AlertDialog
    // Apply waits for a language instead of failing after the dialog is gone.
    fun syncApply() {
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.isEnabled = checked.any { it }
    }
    dialog = android.app.AlertDialog.Builder(this)
        .setTitle(title)
        .setMultiChoiceItems(langs, checked) { _, which, isChecked ->
            checked[which] = isChecked
            syncApply()
        }
        .setPositiveButton("Apply") { _, _ ->
            onConfirm(langs.indices.filter { checked[it] }.map { langs[it] }.toSet())
        }
        .setNegativeButton("Cancel", null)
        .showStyled()
    syncApply()
}
