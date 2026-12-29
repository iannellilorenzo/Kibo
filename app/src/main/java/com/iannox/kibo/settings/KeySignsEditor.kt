package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.panels.Symbols
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.CardDrag
import com.iannox.kibo.ui.CardGestures
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.onTextChanged
import com.iannox.kibo.ui.paintChoice
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textButton
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.writing.TextScan

/** The letters, the digits and the symbols drawn as a grid: tap one to choose the signs that holding it offers. Those with signs of the user's stand out. */
internal class KeySignsEditor(private val activity: SettingsActivity) {
    private var page = LETTERS
    /** The keys on show and those that stand out: a grid built again under a finger would lose its tap. */
    private var drawn: Any? = null
    private fun dp(value: Int) = activity.dp(value)
    private val grid = activity.column { layoutParams = fullWidth().apply { topMargin = dp(10) } }

    val view: View = activity.titledSection(
        R.string.held_signs, R.string.held_signs_desc,
        activity.choiceButtons(listOf(LETTERS to "ABC", SYMBOLS to "?123", MORE_SYMBOLS to "=\\<"), initial = page, radiusDp = 10, heightDp = 36) {
            page = it
            render()
        },
        grid,
        topDp = 0
    )

    init {
        render()
        // A reset of the page, a key moved, or another language.
        activity.settingRowRefreshers += ::render
    }

    private fun render() {
        val rows = when (page) {
            LETTERS -> letterRows()
            SYMBOLS -> (DIGITS + CustomLayouts.sym1Chars(activity)).chunked(KEYS_PER_ROW)
            else -> CustomLayouts.sym2Chars(activity).chunked(KEYS_PER_ROW)
        }
        val chosen = CustomLayouts.heldSigns(activity).keys
        if (drawn == rows to chosen) return
        drawn = rows to chosen
        grid.removeAllViews()
        val columns = rows.maxOf { it.length }.coerceAtLeast(KEYS_PER_ROW)
        for (keys in rows) grid.addView(LinearLayout(activity).apply {
            layoutParams = fullWidth(dp(38)).apply { bottomMargin = dp(4) }
            for (key in keys) addView(createKey(key, key.code in chosen), cell())
            repeat(columns - keys.length) { addView(View(context), cell()) }
        })
    }

    private fun language() = LanguageSettings.getActiveLanguage(activity)
    private fun letterRows() = CustomLayouts.letterRows(activity, language())

    private fun cell() = stretched(MATCH).apply { setMargins(dp(2), 0, dp(2), 0) }

    private fun createKey(key: Char, isChosen: Boolean) = activity.textButton(key.toString(), 15f) { choose(key) }.apply {
        paintChoice(isChosen, radiusDp = 8)
        setPadding(0, 0, 0, 0)
    }

    private fun usualSigns(key: Char): List<String> = when {
        !key.isDigit() -> KeyboardLayouts.letterAlternates(key.code, language(), false, letterRows().first())?.map(Char::toString)
            ?: KrustBridge.getAlternates(key.code).map(Char::toString)
        KeyboardSettings.DIGIT_SIGNS.get(activity) == KeyboardSettings.DIGIT_SIGNS_NONE -> emptyList()
        else -> KeyboardLayouts.digitAlternates(key.code, KeyboardSettings.DIGIT_SIGNS.get(activity) == KeyboardSettings.DIGIT_SIGNS_LOW_TOO).orEmpty()
    }

    private fun choose(key: Char) {
        val before = CustomLayouts.heldSigns(activity)[key.code]
        val picker = SignPicker(key, before ?: usualSigns(key))
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.held_signs_of, key.toString()))
            .setView(ScrollView(activity).apply { addView(picker.view) })
            .setPositiveButton(activity.getString(R.string.set)) { _, _ ->
                CustomLayouts.setHeldSigns(activity, key, picker.signs.takeIf { it != usualSigns(key) })
            }
            .setNegativeButton(activity.getString(R.string.cancel), null)
            .apply {
                if (before != null) setNeutralButton(activity.getString(R.string.reset)) { _, _ -> CustomLayouts.setHeldSigns(activity, key, null) }
            }
            .showStyled()
    }

    /** The [signs] chosen so far, over all those there are to choose from. */
    private inner class SignPicker(key: Char, first: List<String>) {
        var signs = first
            private set
        private val chosen = activity.column()
        private val advice = activity.rowSubtitle("", bottomDp = 8)
        private val offered = HashMap<String, TextView>()

        val view = activity.column {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(advice)
            addView(chosen)
            addView(createField(), fullWidth().apply { topMargin = dp(8) })
            val accents = if (key.isLetter()) KeyboardLayouts.accentsOf(key) else emptyList()
            for (section in listOf(Symbols.Section(R.string.held_signs_accents, "", accents)) + Symbols.SECTIONS) if (!section.wide && section.signs.isNotEmpty()) {
                addView(activity.textView(activity.getString(section.name), 13f, Typeface.DEFAULT_BOLD) { setPadding(0, dp(14), 0, dp(6)) })
                for (some in section.shown().chunked(OFFERED_PER_ROW)) addView(LinearLayout(activity).apply {
                    isBaselineAligned = false
                    for (sign in some) addView(createSign(sign) { toggle(sign) }.also { offered[sign] = it }, cell())
                    repeat(OFFERED_PER_ROW - some.size) { addView(View(context), cell()) }
                }, fullWidth(dp(40)).apply { bottomMargin = dp(4) })
            }
        }

        init {
            show()
        }

        private fun createSign(sign: String, onTap: () -> Unit) = activity.textView(sign, 18f) {
            gravity = Gravity.CENTER
            paintChoice(false, radiusDp = 10)
            setOnClickListener { onTap() }
        }

        private fun createField() = activity.writingField(R.string.held_signs_other, "", R.color.key_action_bg).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            onTextChanged { typed ->
                if (typed.isEmpty()) return@onTextChanged
                for (sign in TextScan.characters(typed)) if (sign.isNotBlank() && sign !in signs) toggle(sign)
                // Not from inside the change it is told of.
                post { text.clear() }
            }
        }

        private fun toggle(sign: String) {
            if (sign !in signs && signs.size == CustomLayouts.MAX_HELD_SIGNS) {
                view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                return
            }
            signs = if (sign in signs) signs - sign else signs + sign
            show()
        }

        private fun show() {
            for ((sign, button) in offered) button.paintChoice(sign in signs, radiusDp = 10)
            advice.text = activity.getString(if (signs.isEmpty()) R.string.held_signs_none else R.string.held_signs_order, CustomLayouts.MAX_HELD_SIGNS)
            chosen.removeAllViews()
            val drag = CardDrag<String>(chosen) { order ->
                signs = order
                // Posted: the sign let go still has to see its finger leave.
                chosen.post(::show)
            }
            for (some in signs.chunked(CHOSEN_PER_ROW)) chosen.addView(LinearLayout(activity).apply {
                isBaselineAligned = false
                for (sign in some) addView(createChosen(sign, drag), cell())
                repeat(CHOSEN_PER_ROW - some.size) { addView(View(context), cell()) }
            }, fullWidth(dp(44)).apply { bottomMargin = dp(4) })
        }

        private fun createChosen(sign: String, drag: CardDrag<String>) = createSign(sign) { toggle(sign) }.apply {
            paintChoice(true, radiusDp = 12)
            drag.add(sign, this)
            setOnTouchListener(CardGestures(this, object : CardGestures.Listener {
                override fun onTap() {
                    performClick()
                }
                override fun onHeld() {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                override fun onAsked() {}
            }, drag))
        }
    }

    private companion object {
        const val LETTERS = 0
        const val SYMBOLS = 1
        const val MORE_SYMBOLS = 2
        const val DIGITS = "1234567890"
        const val KEYS_PER_ROW = 10
        const val OFFERED_PER_ROW = 7
        /** As over the key. */
        const val CHOSEN_PER_ROW = 5
    }
}
