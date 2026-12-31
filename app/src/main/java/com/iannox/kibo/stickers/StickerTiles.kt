package com.iannox.kibo.stickers

import android.app.Activity
import android.view.View
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.uiColor

/** All of the user's stickers, in rows, to pick one by the name of its file. */
internal fun Activity.stickerTiles(onPick: (String) -> Unit): List<View> {
    val thumbnails = Thumbnails(Stickers.folder(this), kept = 1)
    return evenRows(Stickers.all(this, StickerFolders.NONE).mapIndexed { i, name ->
        ImageView(this).apply {
            contentDescription = getString(R.string.sticker_number, i + 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = rippleBackground(12, uiColor(R.color.key_action_bg))
            thumbnails.show(name, this)
            setOnClickListener { onPick(name) }
        }
    }, perRow = 4, heightDp = 70)
}
