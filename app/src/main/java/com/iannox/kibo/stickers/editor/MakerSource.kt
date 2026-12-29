package com.iannox.kibo.stickers.editor

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.stickers.StickerDrafts
import com.iannox.kibo.stickers.StickerPickerActivity
import com.iannox.kibo.stickers.StickerProject
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.Stickers

/** What the sticker maker is opened with. */
internal class MakerSource private constructor(
    val pictures: List<Uri>,
    /** The user's sticker they start from, if it is one. */
    val edited: String? = null,
    /** How it was made, if that was kept: [pictures] are then what it was made of. */
    val project: StickerProject? = null,
    /** The one left halfway it goes on with. */
    val draft: StickerDrafts.Draft? = null
) {
    companion object {
        /** The one of the [StickerDrafts] to go on with, in place of any picture. */
        const val EXTRA_DRAFT = "draft"

        /** Null if there is nothing to make stickers of. */
        fun of(context: Context, intent: Intent): MakerSource? {
            intent.getStringExtra(EXTRA_DRAFT)?.let { id ->
                val (draft, picture) = StickerDrafts.read(context, id) ?: return null
                return MakerSource(listOf(picture), draft.edited, draft.project, draft)
            }
            val pictures = picturesIn(intent).ifEmpty { return null }
            val edited = pictures.singleOrNull()?.let { Stickers.own(context, it) }?.name ?: return MakerSource(pictures)
            val source = StickerProjects.source(context, edited)
            val project = source?.let { StickerProjects.read(context, edited) } ?: return MakerSource(pictures, edited)
            return MakerSource(listOf(KiboClipboardProvider.getUriForProject(context, source)), edited, project)
        }

        /** Android puts there what an app shares, however it was sent. */
        private fun picturesIn(intent: Intent): List<Uri> {
            val clip = intent.clipData ?: return emptyList()
            // A path to a file would be opened as Kibo's own.
            return List(clip.itemCount) { clip.getItemAt(it).uri }.filter { it?.scheme == ContentResolver.SCHEME_CONTENT }
                .take(StickerPickerActivity.MAX_AT_ONCE)
        }
    }
}
