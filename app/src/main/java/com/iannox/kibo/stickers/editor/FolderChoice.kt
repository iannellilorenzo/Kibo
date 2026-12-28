package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.widget.HorizontalScrollView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.emoji.askEmoji
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.wrapped

/** The folder the new stickers go to: [picked] at first. */
internal class FolderChoice(private val activity: Activity, picked: Int) {
    var picked = picked
        private set

    private val choices = activity.row()

    val view = HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled = false
        addView(choices)
    }

    init {
        show()
    }

    private fun show(): Unit = with(activity) {
        choices.removeAllViews()
        add(choice(getString(R.string.sticker_folder_none), StickerFolders.NONE))
        for (one in StickerFolders.all(this)) add(choice(one.emoji, one.id).apply {
            contentDescription = getString(R.string.sticker_folder_name, one.emoji)
        })
        add(choiceButton(getString(R.string.sticker_folder_new), picked = false, onClick = ::askNew))
    }

    private fun add(choice: TextView) = choices.addView(choice.apply {
        minWidth = activity.dp(52)
        setPadding(activity.dp(14), 0, activity.dp(14), 0)
    }, wrapped(activity.dp(44)).apply { marginEnd = activity.dp(6) })

    private fun choice(label: String, id: Int) = activity.choiceButton(label, id == picked) { pick(id) }

    private fun askNew() = activity.askEmoji(R.string.sticker_folder_emoji) { pick(StickerFolders.add(activity, it).id) }

    private fun pick(id: Int) {
        picked = id
        show()
    }
}
