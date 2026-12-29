package com.iannox.kibo.settings

import android.content.Context
import android.view.inputmethod.EditorInfo
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.KeyRows
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.words.LanguageSettings

/** A key of [KeyboardPreviewView], which writes a sign where the keyboard has an icon. */
internal class PreviewKey(
    val spec: KeySpec,
    val label: String,
    /** What its corner tells of; null for nothing. */
    val hint: String?
) {
    /** Of a letter or a digit, what it writes. */
    val char = label.singleOrNull()?.takeIf { it.isLetterOrDigit() }

    companion object {
        /** The page of letters as the settings now make it, row by row. */
        fun rows(context: Context): List<List<PreviewKey>> {
            val language = LanguageSettings.getActiveLanguage(context)
            val letters = CustomLayouts.letterRows(context, language)
            val corners = KeyboardSettings.getSwipeUpChoices(context)
            val held = CustomLayouts.heldSigns(context)
            val hasHints = KeyboardSettings.KEY_HINTS.get(context)
            val spaceLabel = KeyboardLayouts.spaceLabel(LanguageSettings.getWritingLanguages(context))
            return KeyRows(EditorInfo.IME_ACTION_NONE, splitGap = 0f).letters(
                letters,
                KrustBridge.SHIFT_OFF,
                numberRow = KeyboardSettings.NUMBER_ROW.get(context),
                commaKey = ',',
                emojiKey = KeyboardSettings.EMOJI_KEY_PLACEMENT.get(context) == KeyboardSettings.EMOJI_KEY_OWN
            ).map { row ->
                row.map { key ->
                    val isChar = key.label.singleOrNull()?.isLetterOrDigit() == true
                    val hint = if (hasHints && isChar) {
                        KeyboardLayouts.letterHint(key.code, language, false, letters[0], corners[key.code.toChar()], held)
                    } else {
                        null
                    }
                    PreviewKey(key, labelOf(key, spaceLabel), hint?.toString())
                }
            }
        }

        private fun labelOf(key: KeySpec, spaceLabel: String) = when (key.code) {
            ' '.code -> spaceLabel
            KeySpec.KEY_EMOJI -> "☺"
            KrustBridge.KEY_ENTER -> "⏎"
            else -> key.label
        }
    }
}
