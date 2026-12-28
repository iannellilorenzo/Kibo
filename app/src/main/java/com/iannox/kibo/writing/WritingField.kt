package com.iannox.kibo.writing

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.iannox.kibo.keyboard.FieldKind

/** What a text field asks of the keyboard while it is written in. */
internal class WritingField(
    val kind: FieldKind = FieldKind.TEXT,
    /** False in password fields and when the user or the app wants incognito typing. */
    val learningAllowed: Boolean = true,
    /** False for addresses and passwords, and where the app asks for no suggestions, as for user names. */
    val autoCorrectAllowed: Boolean = true,
    /** Caps modes to ask the editor for, from the field's input type; 0 for addresses and passwords. */
    val capsRequest: Int = 0,
    /** The kinds of pictures the app takes from the keyboard. */
    val pictures: List<String> = emptyList(),
    /** Of numbers, dates or times: sums are of use there, words are not. */
    val isNumeric: Boolean = false,
    /** Whether a browser shows it. */
    val isWebPage: Boolean = false
) {
    /**
     * Only what the keys say is written: a password's dots hide any help given, and the bar would
     * show its letters.
     */
    val literal: Boolean get() = kind == FieldKind.PASSWORD || kind == FieldKind.PHONE

    companion object {
        fun of(inputType: Int, imeOptions: Int, incognito: Boolean = false, pictures: List<String> = emptyList()): WritingField {
            val kind = FieldKind.of(inputType)
            val inputClass = inputType and InputType.TYPE_MASK_CLASS
            return WritingField(
                kind = kind,
                learningAllowed = !incognito && kind != FieldKind.PASSWORD &&
                    (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0,
                autoCorrectAllowed = kind == FieldKind.TEXT && (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0,
                capsRequest = if (kind == FieldKind.TEXT) capsRequest(inputType) else 0,
                pictures = pictures,
                isNumeric = inputClass == InputType.TYPE_CLASS_NUMBER || inputClass == InputType.TYPE_CLASS_DATETIME,
                isWebPage = inputClass == InputType.TYPE_CLASS_TEXT &&
                    (inputType and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
            )
        }

        private fun capsRequest(inputType: Int): Int {
            if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return 0
            val requested = inputType and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            // Many plain text fields declare no caps mode; sentence caps is what users expect there.
            return if (requested != 0) requested else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
    }
}
