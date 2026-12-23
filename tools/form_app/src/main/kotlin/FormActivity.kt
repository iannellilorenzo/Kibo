package com.iannox.kibo.form

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout

/**
 * A login, which [FormFiller] fills, a field that starts over at every letter, as some web pages' do,
 * and one that does not tell where its cursor is.
 */
class FormActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 160, 40, 0)
        }
        fun field(name: String, type: Int, autofillHint: String) = form.addView(EditText(this).apply {
            contentDescription = name
            hint = name
            inputType = InputType.TYPE_CLASS_TEXT or type
            setAutofillHints(autofillHint)
        })
        field("username", InputType.TYPE_TEXT_VARIATION_NORMAL, View.AUTOFILL_HINT_USERNAME)
        field("password", InputType.TYPE_TEXT_VARIATION_PASSWORD, View.AUTOFILL_HINT_PASSWORD)
        form.addView(EditText(this).apply {
            contentDescription = "restarting"
            hint = "restarting"
            inputType = InputType.TYPE_CLASS_TEXT
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) =
                    getSystemService(InputMethodManager::class.java).restartInput(this@apply)
            })
        })
        form.addView(object : EditText(this) {
            // As fields that apps draw themselves may do: the text can be read, but neither its styles
            // nor where the cursor is.
            override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
                super.onCreateInputConnection(outAttrs)?.let {
                    object : InputConnectionWrapper(it, false) {
                        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = null
                        override fun getTextBeforeCursor(n: Int, flags: Int) = super.getTextBeforeCursor(n, 0)
                        override fun getTextAfterCursor(n: Int, flags: Int) = super.getTextAfterCursor(n, 0)
                    }
                }
        }.apply {
            contentDescription = "untold"
            hint = "untold"
            inputType = InputType.TYPE_CLASS_TEXT
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        })
        setContentView(form)
    }
}
