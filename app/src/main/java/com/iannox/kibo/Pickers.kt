package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import android.widget.ScrollView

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

/** Of a [type] such as image or video, to be answered as [request]. */
internal fun Activity.pickMedia(type: String, request: Int) {
    val picker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Intent(MediaStore.ACTION_PICK_IMAGES)
    else Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
    @Suppress("DEPRECATION")
    startActivityForResult(picker.setType(type), request)
}
