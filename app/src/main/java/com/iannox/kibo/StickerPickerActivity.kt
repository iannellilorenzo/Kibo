package com.iannox.kibo

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast

/** Asks for the pictures to make stickers of, over the app being written in: a keyboard can not ask by itself. */
class StickerPickerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Made anew after Android closed Kibo behind the picker, it is still waiting for the answer.
        if (savedInstanceState == null) startActivityForResult(picker(), REQ_PICTURES)
    }

    private fun picker() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
            .putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, minOf(MAX_AT_ONCE, MediaStore.getPickImagesMaxLimit()))
    } else {
        Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val clip = data?.clipData
        val pictures: List<Uri> = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
        if (resultCode != RESULT_OK || pictures.isEmpty()) {
            finish()
            return
        }
        // Finished only once done: the right to read the pictures goes with this screen. The manifest keeps
        // it from being made anew meanwhile, as the new one would never be told to finish.
        Thread {
            val refused = pictures.asReversed().count { !add(it) }
            runOnUiThread {
                if (refused > 0) {
                    val texts = AppLanguage.localize(this).resources
                    Toast.makeText(this, texts.getQuantityString(R.plurals.stickers_refused, refused, refused), Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }.start()
    }

    private fun add(picture: Uri) = try {
        Stickers.add(this, picture)
        true
    } catch (_: Throwable) {
        // Broken, too large even for the memory, or no longer there.
        false
    }

    private companion object {
        const val REQ_PICTURES = 1
        const val MAX_AT_ONCE = 30
    }
}
