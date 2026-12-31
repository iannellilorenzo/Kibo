package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.stickers.whatsapp.WhatsAppPackActivity
import com.iannox.kibo.stickers.whatsapp.WhatsAppPacks
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.toggleRow
import java.io.File

/** Asks what goes with the stickers of a folder, over the app being written in, and shares them as a [StickerArchive]. */
class StickerShareActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val folder = StickerFolders.find(this, intent.getIntExtra(EXTRA_FOLDER, StickerFolders.NONE)) ?: return finish()
        val stickers = Stickers.all(this, folder.id)
        val sounds = materialSwitch(true) {}
        val words = materialSwitch(true) {}
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.pack_share, folder.emoji))
            .setView(column {
                setPadding(dp(20), dp(4), dp(20), 0)
                addView(rowSubtitle(getString(R.string.pack_share_desc), bottomDp = 12))
                if (stickers.any { StickerSounds.of(Stickers.file(context, it)).exists() }) addView(toggleRow(R.string.pack_sounds, R.string.pack_sounds_desc, sounds))
                if (stickers.any { StickerWords.of(context, it).isNotEmpty() }) {
                    addView(toggleRow(R.string.pack_words, R.string.pack_words_send_desc, words), fullWidth().apply { topMargin = dp(12) })
                }
            })
            .setPositiveButton(getString(R.string.sticker_folder_share), null)
            .setNegativeButton(getString(R.string.cancel), null)
            .apply {
                if (WhatsAppPacks.installed(context).isNotEmpty()) setNeutralButton(getString(R.string.whatsapp)) { _, _ ->
                    startActivity(Intent(context, WhatsAppPackActivity::class.java).putExtra(WhatsAppPackActivity.EXTRA_FOLDER, folder.id))
                }
            }
            .setOnDismissListener { finish() }
            .showStyled()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
            button.isEnabled = false
            val withSounds = sounds.isChecked
            val withWords = words.isChecked
            inBackground({ StickerArchive.prepare(this, folder, withWords, withSounds) }, evenIfGone = true) { pack ->
                if (isFinishing) return@inBackground
                if (pack == null) {
                    Toast.makeText(this, getString(R.string.sticker_folder_not_shared), Toast.LENGTH_LONG).show()
                } else {
                    sharePack(pack)
                }
                dialog.dismiss()
            }
        }
    }

    companion object {
        /** The number of its [StickerFolder]. */
        const val EXTRA_FOLDER = "folder"
    }
}

/** Asks which app to send a [StickerArchive] with. */
internal fun Activity.sharePack(pack: File) {
    val uri = KiboClipboardProvider.getUriForPack(this, pack)
    val send = Intent(Intent.ACTION_SEND).setType(StickerArchive.MIME).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The chooser passes the permission on only for what is in the clip.
    send.clipData = ClipData.newRawUri(null, uri)
    startActivity(Intent.createChooser(send, null))
}
