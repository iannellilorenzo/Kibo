package com.iannox.kibo

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** What a text field asks of the keyboard while it is written in. */
internal class WritingField(
    val kind: FieldKind = FieldKind.TEXT,
    /** False in password fields and when the app requests incognito typing. */
    val learningAllowed: Boolean = true,
    /** Addresses and passwords are typed as they are, never corrected. */
    val autoCorrectAllowed: Boolean = true,
    /** Caps modes to ask the editor for, from the field's input type; 0 for addresses and passwords. */
    val capsRequest: Int = 0
) {
    companion object {
        fun of(inputType: Int, imeOptions: Int): WritingField {
            val kind = FieldKind.of(inputType)
            val isPassword = isPassword(inputType)
            return WritingField(
                kind = kind,
                learningAllowed = !isPassword && (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0,
                autoCorrectAllowed = !isPassword && kind == FieldKind.TEXT,
                capsRequest = if (isPassword || kind != FieldKind.TEXT) 0 else capsRequest(inputType)
            )
        }

        private fun isPassword(inputType: Int): Boolean {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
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
