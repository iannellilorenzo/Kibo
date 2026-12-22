package com.iannox.kibo.form

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout

/** A login, which [FormFiller] fills. */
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
        setContentView(form)
    }
}
