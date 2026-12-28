package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.uiColor
import java.io.InputStream

/** Shows a pack of stickers or a template someone shared, a [StickerArchive], and asks whether to add it. */
class StickerPackActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A path to a file would be opened as Kibo's own.
        val pack = intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT } ?: return finish()
        Thread {
            val opened = open(pack) { input ->
                StickerArchive.peek(this, input, SHOWN)?.let { contents ->
                    contents to contents.pictures.mapNotNull(::thumbnail) + contents.designs.map { StickerTemplates.sample(it, picture = null) }
                }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val (contents, pictures) = opened ?: return@runOnUiThread say(getString(R.string.not_a_pack))
                ask(pack, contents, pictures.map { picture ->
                    ImageView(this).apply {
                        setImageBitmap(picture)
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        background = roundedBox(uiColor(R.color.key_action_bg), 12)
                    }
                })
            }
        }.start()
    }

    private fun ask(pack: Uri, contents: StickerArchive.Contents, pictures: List<View>) {
        fun count(of: Int, count: Int) = if (count > 0) resources.getQuantityString(of, count, count) else null
        val stickers = count(R.plurals.pack_stickers, contents.stickers)
        val templates = count(R.plurals.pack_templates, contents.templates)
        val parts = listOfNotNull(if (stickers != null && contents.hasSounds) getString(R.string.pack_with_sounds, stickers) else stickers, templates)
        val isAlone = pictures.size == 1
        val words = materialSwitch(true) {}
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (stickers == null) getString(R.string.template_add) else getString(R.string.pack_add, contents.emoji).trim())
            .setView(ScrollView(this).apply {
                addView(column {
                    setPadding(dp(20), dp(4), dp(20), 0)
                    addView(rowSubtitle(if (stickers == null) getString(R.string.template_add_desc) else parts.joinToString("\n"), bottomDp = 10))
                    evenRows(pictures, perRow = if (isAlone) 1 else 4, heightDp = if (isAlone) 160 else 70).forEach(::addView)
                    if (contents.hasWords) addView(toggleRow(R.string.pack_words, R.string.pack_words_desc, words), fullWidth().apply { topMargin = dp(10) })
                })
            })
            .setPositiveButton(getString(R.string.add), null)
            .setNegativeButton(getString(R.string.cancel), null)
            .setOnDismissListener { finish() }
            .showStyled()
        // Set here, it does not close the dialog: the right to read the pack goes with the screen.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
            button.isEnabled = false
            // What was added by then would stay.
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            dialog.setCancelable(false)
            dialog.setTitle(getString(R.string.pack_adding))
            val withWords = words.isChecked
            Thread {
                val result = open(pack) { StickerArchive.read(this, it, isPack = true, withWords) }
                runOnUiThread {
                    dialog.dismiss()
                    say(if (result == null || result.isEmpty) getString(R.string.not_a_pack) else result.tell(this))
                }
            }.start()
        }
    }

    /** Someone else made it: it may be of any size. */
    private fun thumbnail(picture: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(picture, 0, picture.size, size)
        return BitmapFactory.decodeByteArray(picture, 0, picture.size, BitmapFactory.Options().apply {
            inSampleSize = (maxOf(size.outWidth, size.outHeight) / THUMBNAIL_PX).coerceAtLeast(1)
        })
    }

    private fun <T> open(pack: Uri, read: (InputStream) -> T): T? = try {
        contentResolver.openInputStream(pack)?.use(read)
    } catch (_: Throwable) {
        // No longer there, or made to be too much for the memory.
        null
    }

    private fun say(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    private companion object {
        const val SHOWN = 8
        const val THUMBNAIL_PX = 256
    }
}
