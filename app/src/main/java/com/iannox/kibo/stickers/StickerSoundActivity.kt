package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.editor.ClipPlayer
import com.iannox.kibo.stickers.editor.clipSliders
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import java.io.File

/** Gives a sticker a sound, from a song or a video, over the app being written in. Or lets it be heard, changed and taken away. */
class StickerSoundActivity : Activity() {
    private lateinit var sticker: File
    private var player: ClipPlayer? = null
    private var dialog: AlertDialog? = null
    private var listen: Button? = null
    private var heard = false
    private var picking = false

    // The part to hear, and to give the sticker.
    private var fromMs = 0
    private var lengthMs = Int.MAX_VALUE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sticker = File(Stickers.folder(this), intent.getStringExtra(EXTRA_STICKER).orEmpty())
        when {
            !sticker.isFile -> finish()
            // Made anew after Android closed Kibo behind the picker, it is still waiting for the answer.
            savedInstanceState?.getBoolean(PICKING) == true -> picking = true
            StickerSounds.of(sticker).exists() -> showSound()
            else -> pickSound()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(PICKING, picking)
    }

    override fun onPause() {
        super.onPause()
        hear(false)
    }

    override fun onDestroy() {
        player?.release()
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }

    /** [view] with what to do with it. Closing it closes the screen. */
    private fun ask(view: View, build: AlertDialog.Builder.() -> Unit): AlertDialog {
        dialog?.setOnDismissListener(null)
        return AlertDialog.Builder(this)
            .setTitle(getString(R.string.sticker_sound))
            .setView(view)
            .apply(build)
            .setOnDismissListener { finish() }
            .showStyled()
            .also { dialog = it }
    }

    private fun showSound() {
        ask(column {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(rowSubtitle(getString(R.string.sticker_sound_desc), bottomDp = 12))
            addView(listenButton(Uri.fromFile(StickerSounds.of(sticker))))
        }) {
            setPositiveButton(getString(R.string.change)) { dialog, _ ->
                (dialog as AlertDialog).setOnDismissListener(null)
                hear(false)
                pickSound()
            }
            setNegativeButton(getString(R.string.remove)) { _, _ -> StickerSounds.remove(this@StickerSoundActivity, sticker) }
            setNeutralButton(getString(R.string.cancel), null)
        }
    }

    /** Plays [sound], or stops it. */
    private fun listenButton(sound: Uri): View {
        player?.release()
        player = ClipPlayer(this, sound)
        return actionButton(getString(R.string.listen), accent = false) { hear(!heard) }.also { listen = it }
    }

    private fun hear(on: Boolean) {
        heard = on
        listen?.text = getString(if (on) R.string.stop else R.string.listen)
        if (on) player?.play(fromMs, lengthMs) else player?.pause()
    }

    private fun pickSound() = try {
        picking = true
        startActivityForResult(
            Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*")),
            REQ_SOUND
        )
    } catch (_: ActivityNotFoundException) {
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        picking = false
        val sound = data?.data
        if (resultCode != RESULT_OK || sound == null) return finish()
        Thread {
            val durationMs = durationMs(this, sound, "audio/")
            runOnUiThread {
                when {
                    isDestroyed -> Unit
                    durationMs == 0 -> refuse()
                    else -> showClip(sound, durationMs)
                }
            }
        }.start()
    }

    private fun refuse() {
        Toast.makeText(this, getString(R.string.sticker_sound_not_read), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun showClip(sound: Uri, durationMs: Int) {
        val most = minOf(StickerSound.MAX_MS, durationMs)
        fromMs = 0
        lengthMs = most
        val dialog = ask(column {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(clipSliders(durationMs, most, most) { from, length ->
                fromMs = from
                lengthMs = length
                if (heard) hear(true)
            })
            addView(listenButton(sound).margins { topMargin = dp(14) })
        }) {
            setPositiveButton(getString(R.string.set), null)
            setNegativeButton(getString(R.string.cancel), null)
        }
        // Set here, it does not close the dialog: the right to read the sound goes with the screen.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
            button.isEnabled = false
            hear(false)
            dialog.setTitle(getString(R.string.sticker_sound_working))
            Thread {
                val done = try {
                    StickerSounds.set(this, sticker, sound, fromMs, lengthMs) { !isFinishing }
                } catch (_: Throwable) {
                    // Broken, or of a kind the phone can not read.
                    false
                }
                runOnUiThread { if (done) finish() else if (!isFinishing) refuse() }
            }.start()
        }
    }

    companion object {
        /** The name of its file. */
        const val EXTRA_STICKER = "sticker"
        private const val REQ_SOUND = 1
        private const val PICKING = "picking"
    }
}
