package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.iannox.kibo.R
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.startWriting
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
        wordsDialog(getString(R.string.sticker_words), R.string.sticker_words_desc, R.string.sticker_words_hint, StickerWords.shared(this, stickers)) {
            StickerWords.replaceShared(this, stickers, StickerWords.parse(it))
        }.setOnDismissListener { finish() }
    }

    companion object {
        private const val EXTRA_STICKERS = "stickers"

        /** For [stickers], by the names of their files. */
        fun open(context: Context, stickers: Collection<String>) = try {
            context.startActivity(
                Intent(context, StickerWordsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(EXTRA_STICKERS, stickers.toTypedArray())
            )
        } catch (_: ActivityNotFoundException) {
            // This screen is not there until the phone is first unlocked.
        }
    }
}

/** Asks for a list of words, starting from [words]; [onSet] gets it as it was written. */
internal fun Activity.wordsDialog(title: String, desc: Int, hint: Int, words: List<String>, onSet: (String) -> Unit): AlertDialog {
    val input = wordsField(hint, words.joinToString(", "))
    return AlertDialog.Builder(this)
        .setTitle(title)
        .setView(column {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(rowSubtitle(getString(desc), bottomDp = 10))
            addView(input)
        })
        .setPositiveButton(getString(R.string.set)) { _, _ -> onSet(input.text.toString()) }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
        .also { it.startWriting(input) }
}

internal fun Context.wordsField(hint: Int, words: String = "", fill: Int = R.color.key_action_bg) =
    writingField(hint, words, fill).apply {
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
    background = roundedBox(uiColor(fill), 22, isSunken = true)
    setPadding(dp(16), dp(11), dp(16), dp(11))
}
