package com.iannox.kibo.settings

import android.content.res.ColorStateList
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_PERSONAL
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.emptyListLabel
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.groupedRow
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.subsectionTitle
import com.iannox.kibo.ui.textButton
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.Languages
import com.iannox.kibo.words.PersonalWord
import com.iannox.kibo.words.PersonalWords

/** The user's own words: a form to add one, with a shortcut and its languages, and the list of them. */
internal class PersonalWordsSection(private val activity: SettingsActivity) {
    private val wordInput = createInput(R.string.word_exact_case).apply {
        layoutParams = fullWidth().apply { bottomMargin = dp(8) }
    }
    private val shortcutInput = createInput(R.string.shortcut).apply {
        layoutParams = stretched().apply { marginEnd = dp(8) }
    }
    private val languages = Languages.SUPPORTED.associateWith(::createLanguageBox)
    private val list = activity.column { setPadding(0, dp(2), 0, dp(6)) }

    /** Straight on the page and not in a view of their own, so the search can tell them apart. */
    val rows: Array<View> = arrayOf(
        activity.subsectionTitle(activity.getString(R.string.personal_dictionary)),
        activity.subsectionSubtitle(activity.getString(R.string.personal_dictionary_desc)),
        wordInput,
        activity.row {
            layoutParams = fullWidth().apply { bottomMargin = dp(8) }
            addView(shortcutInput)
            addView(createAddButton())
        },
        activity.row {
            layoutParams = fullWidth().apply { bottomMargin = dp(8) }
            languages.values.forEach(::addView)
        },
        list,
        activity.actionButton(activity.getString(R.string.import_personal_words)) { activity.openFile(REQ_IMPORT_PERSONAL) },
        activity.actionButton(activity.getString(R.string.copy_personal_dictionary), onClick = ::copyAll)
    )

    init {
        refresh()
    }

    fun refresh() {
        list.removeAllViews()
        val entries = PersonalWords.list(activity)
        if (entries.isEmpty()) list.addView(activity.emptyListLabel(activity.getString(R.string.no_personal_words)))
        for ((i, entry) in entries.withIndex()) {
            list.addView(activity.groupedRow(i, entries.size).apply {
                addView(createSummary(entry))
                addView(activity.iconButton(R.drawable.ic_set_close, activity.getString(R.string.delete_item, entry.word)) {
                    PersonalWords.delete(activity, entry.id)
                    refresh()
                    activity.reloadDictionaries()
                })
            })
        }
    }

    private fun createSummary(entry: PersonalWord) = activity.column {
        val languages = entry.languages.joinToString(" · ")
        val details = if (entry.shortcut.isEmpty()) languages
        else activity.getString(R.string.shortcut_and_languages, entry.shortcut, languages)
        layoutParams = stretched()
        addView(activity.textView(entry.word, 15f, MEDIUM_FONT))
        addView(activity.textView(details, 12f) { alpha = 0.65f })
    }

    private fun createInput(hint: Int) = EditText(activity).apply {
        this.hint = activity.getString(hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        textSize = 14f
        setTextColor(activity.uiColor(R.color.key_text))
        setHintTextColor(withAlpha(activity.uiColor(R.color.key_text), 0x99))
        background = activity.roundedBox(activity.uiColor(R.color.kb_background), 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    private fun createLanguageBox(lang: String) = CheckBox(activity).apply {
        text = lang
        isChecked = true
        setTextColor(activity.uiColor(R.color.key_text))
        buttonTintList = ColorStateList.valueOf(activity.uiColor(R.color.key_enter_bg))
        // Equal shares keep all five languages on narrow phones.
        layoutParams = stretched()
    }

    private fun createAddButton() = activity.textButton(activity.getString(R.string.add), 14f, MEDIUM_FONT, ::addTyped).apply {
        setTextColor(activity.uiColor(R.color.key_enter_text))
        background = activity.rippleBackground(22, activity.uiColor(R.color.key_enter_bg))
        stateListAnimator = null
        minWidth = 0
        minHeight = 0
        setPadding(dp(22), dp(12), dp(22), dp(12))
    }

    private fun addTyped() {
        val word = wordInput.text.toString().trim()
        if (word.isEmpty()) return
        val picked = languages.filterValues { it.isChecked }.keys.toSet()
        if (picked.isEmpty()) {
            activity.showNotice(activity.getString(R.string.pick_a_language), NoticeTone.ERROR)
            return
        }
        PersonalWords.addOrUpdate(activity, word, picked, shortcutInput.text.toString().trim())
        wordInput.setText("")
        shortcutInput.setText("")
        refresh()
        activity.reloadDictionaries()
    }

    private fun copyAll() {
        val tsv = PersonalWords.exportTsv(activity)
        if (tsv.isEmpty()) activity.showNotice(activity.getString(R.string.personal_dictionary_empty))
        else activity.copyText("Kibo Personal Dictionary", tsv, activity.getString(R.string.personal_dictionary_copied))
    }
}

internal fun SettingsActivity.importPersonalWordsFrom(uri: Uri) = inBackground({
    val text = contentResolver.openInputStream(uri)?.use { KiboDictionaryLoader.decodeText(it.readBytes()) }.orEmpty()
    queryFileDisplayName(uri) to text
}) { file ->
    val (name, text) = file ?: ("" to "")
    if (PersonalWords.parseList(text, Languages.ALL).isEmpty()) {
        showNotice(getString(R.string.no_words_in_file), NoticeTone.ERROR, title = getString(R.string.import_failed))
        return@inBackground
    }
    showLanguageSelectionDialog(getString(R.string.assign_languages, name), Languages.ALL) { langs ->
        inBackground({
            PersonalWords.import(this, text, langs).also { reloadDictionaries() }
        }) { added ->
            personalWords?.refresh()
            val count = added ?: 0
            showNotice(
                getString(R.string.imported_summary, resources.getQuantityString(R.plurals.personal_words_count, count, count)),
                NoticeTone.SUCCESS
            )
        }
    }
}
