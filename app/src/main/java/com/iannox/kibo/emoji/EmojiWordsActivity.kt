package com.iannox.kibo.emoji

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.iannox.kibo.R
import com.iannox.kibo.panels.ComingBack
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.stickers.wordsDialog
import com.iannox.kibo.ui.ScreenTheme

/** Asks for the [EmojiWords] of an emoji, over the app being written in: in the emoji panel there are no keys to write them with. */
class EmojiWordsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val emoji = intent.getStringExtra(EXTRA_EMOJI) ?: return finish()
        askEmojiWords(emoji) { ComingBack.to(Panel.EMOJI) }.setOnDismissListener { finish() }
    }

    companion object {
        private const val EXTRA_EMOJI = "emoji"

        fun open(context: Context, emoji: String) = context.startActivity(
            Intent(context, EmojiWordsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(EXTRA_EMOJI, emoji)
        )
    }
}

/** Asks for the words of [emoji], in whatever tone; [onSet] follows once they are kept. */
internal fun Activity.askEmojiWords(emoji: String, onSet: () -> Unit): AlertDialog {
    val base = EmojiData.formsOf(this, emoji)[0]
    return wordsDialog(getString(R.string.emoji_words_of, emoji), R.string.emoji_words_desc, R.string.emoji_words_hint, EmojiWords.of(this, base)) {
        EmojiWords.set(this, mapOf(base to EmojiWords.parse(it)))
        onSet()
    }
}
