package com.iannox.kibo.emoji

import android.app.Activity
import android.app.AlertDialog
import android.widget.ScrollView
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.R
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.uiColor

/** Lets the user pick one of all the emoji; [build] adds to the dialog. */
internal fun Activity.askEmoji(title: Int, build: AlertDialog.Builder.() -> Unit = {}, onPick: (String) -> Unit) {
    val grid = EmojiGridView(this)
    val dialog = AlertDialog.Builder(this)
        .setTitle(getString(title))
        .setView(ScrollView(this).apply { addView(grid) })
        .setNegativeButton(getString(R.string.cancel), null)
        .apply(build)
        .showStyled()
    fun pick(emoji: String) {
        onPick(emoji)
        dialog.dismiss()
    }
    grid.apply {
        setContent(EmojiData.categories(context), uiColor(R.color.key_text), uiColor(R.color.key_action_bg), "")
        tones = KiboPrefs.getEmojiTones(context)
        defaultTone = KiboPrefs.EMOJI_DEFAULT_TONE.get(context)
        this.onPick = ::pick
        onPickForm = { _, form -> pick(form) }
    }
}
