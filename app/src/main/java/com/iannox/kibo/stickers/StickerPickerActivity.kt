package com.iannox.kibo.stickers

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.stickers.editor.StickerMakerActivity
import com.iannox.kibo.ui.AppLanguage
import com.iannox.kibo.ui.mediaPicker

/** Asks for the pictures and videos to make stickers of, over the app being written in: a keyboard can not ask by itself. */
class StickerPickerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Made anew after Android closed Kibo behind the picker, it is still waiting for the answer.
        if (savedInstanceState == null) startActivityForResult(picker(), REQ_PICTURES)
    }

    /** What only one sticker can have. */
    private val sound get() = intent.getStringExtra(StickerMakerActivity.EXTRA_SOUND)

    private fun picker() = when {
        sound != null -> mediaPicker(null)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Intent(MediaStore.ACTION_PICK_IMAGES)
            .putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, minOf(MAX_AT_ONCE, MediaStore.getPickImagesMaxLimit()))
        else -> Intent(Intent.ACTION_GET_CONTENT).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val clip = data?.clipData
        val pictures: List<Uri> = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
        if (requestCode == REQ_MAKE || resultCode != RESULT_OK || pictures.isEmpty()) {
            finish()
            return
        }
        val folder = intent.getIntExtra(EXTRA_FOLDER, StickerFolders.NONE)
        val asIs = when {
            sound != null -> false
            pictures.size > 1 -> !StickerSettings.STICKER_MANY.get(this)
            // The part of a video always needs to be chosen.
            else -> !StickerSettings.STICKER_TEXT.get(this) && !Stickers.isVideo(this, pictures[0])
        }
        if (asIs) {
            // Nothing else tells that it is at work.
            if (pictures.any { Stickers.isVideo(this, it) }) {
                Toast.makeText(this, AppLanguage.localize(this).getString(R.string.stickers_working), Toast.LENGTH_LONG).show()
            }
            addStickersAndFinish(pictures, folder)
            return
        }
        // It comes back here, which holds the right to read the pictures until then.
        startActivityForResult(
            Intent(this, StickerMakerActivity::class.java)
                .putExtra(EXTRA_FOLDER, folder)
                .putExtra(StickerMakerActivity.EXTRA_SOUND, sound)
                .apply {
                    clipData = ClipData.newRawUri(null, pictures[0]).also { for (picture in pictures.drop(1)) it.addItem(ClipData.Item(picture)) }
                },
            REQ_MAKE
        )
    }

    companion object {
        /** The number of the [StickerFolder] the pictures are for. */
        const val EXTRA_FOLDER = "folder"
        private const val REQ_PICTURES = 1
        private const val REQ_MAKE = 2
        internal const val MAX_AT_ONCE = 30
    }
}
