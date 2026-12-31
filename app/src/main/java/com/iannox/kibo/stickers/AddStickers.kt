package com.iannox.kibo.stickers

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.ui.AppLanguage
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.orNull

/**
 * Closes the screen only once done: the right to read the pictures goes with it. The manifest keeps it from
 * being made anew meanwhile, as the new one would never be told to close.
 */
internal fun Activity.addStickersAndFinish(
    pictures: List<Uri>,
    folder: Int,
    design: StickerDesign = StickerDesign.PLAIN,
    words: List<String> = emptyList(),
    tellIfDone: Boolean = false,
    /** Of many, the pace. */
    clip: StickerClip? = null,
    /** One of the user's stickers, to delete once it is made again. */
    replaced: String? = null,
    edited: String? = null,
    /** In place of what the picture sounds like. */
    sound: StickerProjects.Sound? = null,
    isSilent: Boolean = false,
    /** Of what a still picture sounds like, as it has no [clip] to tell. */
    tune: SoundTune = SoundTune(),
    /** Of the [StickerDrafts]: it is finished now. */
    draft: String? = null,
    onProgress: (Float) -> Unit = {}
) = inBackground({
    var silenced = false
    // The first one is added last, to come before the others.
    val refused = pictures.asReversed().withIndex().count { (i, picture) ->
        fun tell(done: Float) = runOnUiThread { onProgress((i + done) / pictures.size) }
        val isAdded = orNull {
            val wanted = if (pictures.size == 1 || clip == null) clip else StickerClip.paced(Stickers.clipOf(this, picture), clip)
            val complete = StickerMaking(this, picture, folder, design, words, wanted, edited, sound, isSilent, tune, ::tell).make()
            if (!complete) silenced = true
            tell(1f)
            true
        }
        isAdded != true
    }
    if (refused == 0 && !silenced && replaced != null) Stickers.delete(this, listOf(replaced))
    if (refused == 0 && draft != null) StickerDrafts.delete(this, draft)
    val texts = AppLanguage.localize(this).resources
    when {
        refused > 0 -> texts.getQuantityString(R.plurals.stickers_refused, refused, refused)
        silenced -> texts.getString(R.string.sticker_sound_not_read)
        tellIfDone -> texts.getString(R.string.stickers_added)
        else -> null
    }
}, evenIfGone = true) { message ->
    if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    finish()
}
