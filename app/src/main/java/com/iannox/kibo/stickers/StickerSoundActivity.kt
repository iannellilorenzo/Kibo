package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.editor.StickerMakerActivity
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import java.io.File

/**
 * Gives a sticker a sound, over the app being written in. Or lets it be heard, changed and taken away. Opened with a
 * sound by another app, it first asks which sticker it is for.
 */
class StickerSoundActivity : Activity() {
    /** Null until it is known. */
    private var sticker: File? = null
    private var dialog: AlertDialog? = null
    private var listen: ListenButton? = null
    private val picker = SoundPicker(
        this, onGivenUp = ::finish,
        use = { sound -> sticker?.let { StickerSounds.set(this, it, sound.file!!, sound.fit) { !isFinishing } } ?: true }
    ) { sound ->
        if (sticker == null) startMaking(sound.file!!.name)
        else if (isFromAnother) Toast.makeText(this, getString(R.string.sound_given), Toast.LENGTH_SHORT).show()
        finish()
    }

    /** The other name is for the other apps, which have no say in what else this screen does. */
    private val isFromAnother get() = intent.component?.className != javaClass.name

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFromAnother) return askWhoseSound(shared() ?: return finish())
        val sticker = File(Stickers.folder(this), intent.getStringExtra(EXTRA_STICKER).orEmpty())
        this.sticker = sticker
        when {
            !sticker.isFile -> finish()
            // Made anew after Android closed Kibo behind the picker, it is still waiting for the answer.
            savedInstanceState?.getBoolean(PICKING) == true -> picker.isWaiting = true
            StickerSounds.of(sticker).exists() -> showSound(sticker)
            else -> pickSound()
        }
    }

    /** A path to a file would be opened as Kibo's own. */
    private fun shared(): Uri? = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
    })?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(PICKING, picker.isWaiting)
    }

    override fun onPause() {
        super.onPause()
        listen?.hear(false)
        picker.pause()
    }

    override fun onDestroy() {
        picker.close()
        close()
        super.onDestroy()
    }

    private fun close() {
        listen?.release()
        listen = null
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
    }

    /** [view] with what to do with it. Closing it closes the screen. */
    private fun ask(title: Int, view: View, build: AlertDialog.Builder.() -> Unit = {}) {
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(title))
            .setView(view)
            .setNeutralButton(getString(R.string.cancel), null)
            .apply(build)
            .setOnDismissListener { finish() }
            .showStyled()
    }

    private fun showSound(sticker: File) = ask(R.string.sticker_sound, column {
        setPadding(dp(20), dp(4), dp(20), 0)
        addView(rowSubtitle(getString(R.string.sticker_sound_desc), bottomDp = 12))
        addView(ListenButton(this@StickerSoundActivity, Uri.fromFile(StickerSounds.of(sticker))).also { listen = it }.view)
    }) {
        setPositiveButton(getString(R.string.change)) { _, _ ->
            close()
            pickSound()
        }
        setNegativeButton(getString(R.string.remove)) { _, _ -> StickerSounds.remove(this@StickerSoundActivity, sticker) }
    }

    private fun pickSound() {
        if (!SoundPicker.canRecord(this)) return picker.fromFile()
        fun choice(name: Int, pick: () -> Unit) = choiceButton(getString(name), picked = false) {
            close()
            pick()
        }
        ask(R.string.sticker_sound, column {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(rowSubtitle(getString(R.string.sound_add_desc), bottomDp = 12))
            addView(evenRows(listOf(choice(R.string.sound_from_file, picker::fromFile), choice(R.string.sound_record, picker::record)), perRow = 2).single())
        })
    }

    private fun askWhoseSound(sound: Uri) = ask(R.string.sound_for, ScrollView(this).apply {
        addView(column {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(accentPill(getString(R.string.sound_new_sticker)) {
                close()
                picker.askPart(sound)
            }, fullWidth().apply { bottomMargin = dp(12) })
            stickerTiles { name -> give(sound, Stickers.file(context, name)) }.forEach(::addView)
        })
    })

    private fun give(sound: Uri, sticker: File) {
        close()
        this.sticker = sticker
        inBackground({ MovingPicture.open(sticker.readBytes()).durationMs }) { picker.askPart(sound, it ?: 0) }
    }

    private fun startMaking(sound: String) = startActivity(
        Intent(this, StickerPickerActivity::class.java).putExtra(StickerMakerActivity.EXTRA_SOUND, sound)
    )

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        picker.isWaiting = false
        val sticker = sticker
        val sound = data?.data
        if (sticker != null && resultCode == RESULT_OK && sound != null) give(sound, sticker) else finish()
    }

    companion object {
        /** The name of its file. */
        const val EXTRA_STICKER = "sticker"
        private const val PICKING = "picking"
    }
}
