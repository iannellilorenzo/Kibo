package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.paintChoice
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textButton
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withButton
import com.iannox.kibo.ui.wrapped
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages

/**
 * The keys of each page drawn as a grid: tap one, type what should take its place, and the two swap.
 * Letters are arranged for one language at a time, and can be copied to others.
 */
internal class KeyLayoutEditor(private val activity: SettingsActivity, private val onNumpadChanged: () -> Unit) {
    private var page = SYMBOLS
    private var language = LanguageSettings.getActiveLanguage(activity)
    private var selectedSlot = NONE

    private val inputMethods = activity.getSystemService(InputMethodManager::class.java)

    private val languageButtons = Languages.SUPPORTED.map(::createLanguageButton)
    private val languageBar = activity.row {
        layoutParams = fullWidth().apply { bottomMargin = dp(10) }
        languageButtons.forEach(::addView)
        addView(activity.textView(activity.getString(R.string.copy_to), 13f, Typeface.DEFAULT_BOLD) {
            background = activity.rippleBackground(14)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { askWhereToCopy() }
        })
    }

    private val grid = activity.column()

    private val prompt = activity.textView("", 13f, Typeface.DEFAULT_BOLD) { layoutParams = stretched() }
    private val input = EditText(activity).apply {
        gravity = Gravity.CENTER
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(1))
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(activity.uiColor(R.color.key_enter_text))
        background = activity.roundedBox(activity.uiColor(R.color.key_enter_bg), 8)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(38)).apply { marginEnd = dp(8) }
    }
    private val swapBar = activity.row {
        isVisible = false
        background = activity.roundedBox(activity.uiColor(R.color.key_action_bg), 10)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        layoutParams = fullWidth().apply { topMargin = dp(8) }
        addView(prompt)
        addView(input)
        addView(activity.textButton(activity.getString(R.string.swap), 13f, onClick = ::swap).apply {
            setTextColor(activity.uiColor(R.color.key_enter_text))
            background = activity.roundedBox(activity.uiColor(R.color.key_enter_bg), 8)
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = wrapped(dp(38))
        })
    }

    val view: View = activity.column {
        addView(createHeader())
        addView(createPageTabs())
        addView(languageBar)
        addView(grid)
        addView(swapBar)
    }

    init {
        render()
    }

    private fun createHeader() = activity.withButton(
        activity.column {
            layoutParams = stretched().apply { marginEnd = dp(8) }
            addView(activity.rowTitle(activity.getString(R.string.key_positions), Typeface.DEFAULT_BOLD))
            addView(activity.rowSubtitle(activity.getString(R.string.key_positions_desc)))
        },
        activity.textButton(activity.getString(R.string.reset), 12f, onClick = ::confirmReset).apply {
            setTextColor(activity.uiColor(R.color.key_text))
            background = activity.roundedBox(activity.uiColor(R.color.key_action_bg), 10)
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = wrapped(dp(34))
        }
    )

    private fun createPageTabs() = activity.choiceButtons(
        listOf(SYMBOLS to "?123", MORE_SYMBOLS to "=\\<", LETTERS to "ABC", NUMPAD to "1 2 3"),
        initial = page,
        radiusDp = 10,
        heightDp = 36
    ) {
        page = it
        deselect()
    }.apply {
        layoutParams = fullWidth().apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        }
    }

    private fun createLanguageButton(lang: String) = activity.textButton(lang, 13f) {
        if (language != lang) {
            language = lang
            deselect()
        }
    }.apply {
        // The names of them all would push the copy button off the screen.
        contentDescription = KeyboardLayouts.spaceLabel(lang)
        shrinkToFit()
        setPadding(0, 0, 0, 0)
        layoutParams = stretched(dp(32)).apply { marginEnd = dp(6) }
    }

    private fun render() {
        languageBar.isVisible = page == LETTERS
        for ((button, lang) in languageButtons.zip(Languages.SUPPORTED)) {
            button.paintChoice(lang == language, radiusDp = 16, idle = R.color.key_bg)
        }
        grid.removeAllViews()
        var slot = 0
        for (keys in keyRows()) {
            grid.addView(LinearLayout(activity).apply {
                layoutParams = fullWidth(dp(38)).apply { bottomMargin = dp(4) }
                for (key in keys) addView(createKey(key, slot++))
            })
        }
    }

    /** The characters of the page's keys, top row first; slots count through them in this order. */
    private fun keyRows(): List<String> {
        fun String.inRowsOf(vararg lengths: Int): List<String> {
            var start = 0
            return lengths.map { substring(start, start + it).also { row -> start += row.length } }
        }
        return when (page) {
            SYMBOLS -> CustomLayouts.sym1Chars(activity).inRowsOf(10, 7, 2)
            MORE_SYMBOLS -> CustomLayouts.sym2Chars(activity).inRowsOf(10, 10, 7, 2)
            NUMPAD -> listOf(CustomLayouts.numpadSigns(activity))
            else -> CustomLayouts.letterRows(activity, language)
        }
    }

    private fun createKey(key: Char, slot: Int): Button = activity.textButton(key.toString(), 15f) { select(key, slot) }.apply {
        paintChoice(slot == selectedSlot, radiusDp = 8)
        setPadding(0, 0, 0, 0)
        layoutParams = stretched(MATCH).apply { setMargins(dp(2), 0, dp(2), 0) }
    }

    private fun select(key: Char, slot: Int) {
        selectedSlot = slot
        prompt.text = activity.getString(R.string.replace_key_with, key.toString())
        input.setText("")
        swapBar.isVisible = true
        render()
        input.requestFocus()
        inputMethods.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun deselect() {
        selectedSlot = NONE
        swapBar.isVisible = false
        render()
    }

    private fun swap() {
        val typed = input.text.firstOrNull() ?: return
        if (selectedSlot == NONE) return
        when {
            typed.isWhitespace() -> {}
            page == NUMPAD -> if (typed.isDigit()) {
                activity.showNotice(activity.getString(R.string.key_positions_no_digits), NoticeTone.ERROR)
            } else {
                CustomLayouts.assignNumpadSign(activity, selectedSlot, typed)
                onNumpadChanged()
            }
            page != LETTERS -> CustomLayouts.assignSymbol(activity, page, selectedSlot, typed)
            KeyboardLayouts.isLetterKey(typed) -> CustomLayouts.assignLetter(activity, language, selectedSlot, typed)
            else -> activity.showNotice(activity.getString(R.string.key_positions_letters_only), NoticeTone.ERROR)
        }
        deselect()
        inputMethods.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun confirmReset() {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.reset_key_layout))
            .setMessage(activity.getString(R.string.reset_key_layout_message))
            .setPositiveButton(activity.getString(R.string.reset)) { _, _ ->
                CustomLayouts.reset(activity)
                onNumpadChanged()
                deselect()
            }
            .setNegativeButton(activity.getString(R.string.cancel), null)
            .showStyled()
    }

    private fun askWhereToCopy() {
        val source = language
        val targets = Languages.SUPPORTED.filter { it != source }
        val names = targets.map(KeyboardLayouts::spaceLabel)
        val checked = BooleanArray(targets.size)
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.copy_letters_to, KeyboardLayouts.spaceLabel(source)))
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(activity.getString(R.string.copy)) { _, _ ->
                val chosen = targets.filterIndexed { i, _ -> checked[i] }
                if (chosen.isEmpty()) return@setPositiveButton
                CustomLayouts.copyLetterRows(activity, source, chosen)
                activity.showNotice(
                    activity.getString(R.string.layout_copied_to, chosen.joinToString(transform = KeyboardLayouts::spaceLabel)),
                    NoticeTone.SUCCESS
                )
            }
            .setNegativeButton(activity.getString(R.string.cancel), null)
            .showStyled()
    }

    private companion object {
        const val NONE = -1
        // The two pages of symbols by the number CustomLayouts knows them by.
        const val LETTERS = 0
        const val SYMBOLS = 1
        const val MORE_SYMBOLS = 2
        const val NUMPAD = 3
    }
}
