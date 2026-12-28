package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.iannox.kibo.R
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha

/** Asks for the [StickerWords] of some stickers, over the app being written in: in their panel there are no keys to write them with. */
class StickerWordsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val stickers = intent.getStringArrayExtra(EXTRA_STICKERS).orEmpty().toList()
        if (stickers.isEmpty()) {
            finish()
            return
        }
        val input = stickerWordsField(StickerWords.shared(this, stickers).joinToString(", "))
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.sticker_words))
            .setView(column {
                setPadding(dp(20), dp(4), dp(20), 0)
                addView(rowSubtitle(getString(R.string.sticker_words_desc), bottomDp = 10))
                addView(input)
            })
            .setPositiveButton(getString(R.string.set)) { _, _ -> StickerWords.replaceShared(this, stickers, StickerWords.parse(input.text.toString())) }
            .setNegativeButton(getString(R.string.cancel), null)
            .setOnDismissListener { finish() }
            .showStyled()
        input.setOnEditorActionListener { _, _, _ -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
    }

    companion object {
        /** The names of their files. */
        const val EXTRA_STICKERS = "stickers"
    }
}

internal fun Context.stickerWordsField(words: String = "", fill: Int = R.color.key_action_bg) =
    writingField(R.string.sticker_words_hint, words, fill).apply {
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    }

/** A rounded field with [text] in it, to write on. */
internal fun Context.writingField(hint: Int, text: String, fill: Int) = EditText(this).apply {
    this.hint = getString(hint)
    setText(text)
    setSelection(text.length)
    textSize = 15f
    setTextColor(uiColor(R.color.key_text))
    setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
    background = roundedBox(uiColor(fill), 22)
    setPadding(dp(16), dp(11), dp(16), dp(11))
}
