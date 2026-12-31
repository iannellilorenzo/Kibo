package com.iannox.kibo.stickers

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.StickerProjects.Sound
import com.iannox.kibo.stickers.editor.ClipPlayer
import com.iannox.kibo.stickers.editor.clipSliders
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.slider

/** Asks for the sound of a sticker, and which part of it to take. The microphone is only for the phone's recorder: Kibo has no right to it. */
internal class SoundPicker(
    private val activity: Activity,
    private val onOpen: () -> Unit = {},
    /** Nothing was picked, or it can not be read. */
    private val onGivenUp: () -> Unit,
    /** Off the main thread, before the question closes. False if the sound can not be used. */
    private val use: (Sound) -> Boolean = { true },
    /** Whether how loud it is gets asked too, as nothing else will. */
    private val asksTune: Boolean = false,
    private val onSound: (Sound) -> Unit
) {
    private var player: ListenButton? = null
    private var dialog: AlertDialog? = null

    val isAsking get() = dialog != null

    /** What this screen asked for and is still waiting for. */
    var isWaiting = false

    fun fromFile() = start(
        Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*", "application/ogg"))
    )

    fun record() = start(Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION))

    private fun start(picker: Intent) = try {
        isWaiting = true
        activity.startActivityForResult(picker, REQ_SOUND)
    } catch (_: ActivityNotFoundException) {
        isWaiting = false
        onGivenUp()
    } catch (_: SecurityException) {
        // The recorder keeps to itself.
        refuse()
    }

    /** False if it is the answer to something else. */
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQ_SOUND) return false
        isWaiting = false
        val sound = data?.data
        if (resultCode == Activity.RESULT_OK && sound != null) askPart(sound) else onGivenUp()
        return true
    }

    /** Which part of [sound] to take. How it goes with what moves for [pictureMs] is asked too, if that is known. */
    fun askPart(sound: Uri, pictureMs: Int = 0) = activity.inBackground({ durationMs(activity, sound, "audio/") }) { durationMs ->
        if (durationMs == null || durationMs == 0) refuse() else askPart(sound, durationMs, pictureMs)
    }

    private fun askPart(sound: Uri, durationMs: Int, pictureMs: Int): Unit = with(activity) {
        // Another was picked while this one was being measured.
        if (isAsking) return@with
        onOpen()
        val most = minOf(StickerSound.MAX_MS, durationMs)
        var from = 0
        var length = most
        var fit = SoundFit()
        val listen = ListenButton(this, sound).also {
            player = it
            // Told apart from the whole of it, or its end would not fade.
            it.take(from, length)
        }
        val fitRow = column()
        fun showFit() {
            fitRow.removeAllViews()
            // Less is left near the end.
            soundFitRow(pictureMs, minOf(length, durationMs - from), fit) { fit = it.copy(tune = fit.tune) }?.let(fitRow::addView)
        }
        showFit()
        val asked = AlertDialog.Builder(this)
            .setTitle(getString(R.string.sticker_sound))
            .setView(ScrollView(this).apply {
                addView(column {
                    setPadding(dp(20), dp(4), dp(20), 0)
                    addView(clipSliders(durationMs, most, most) { newFrom, newLength ->
                        from = newFrom
                        length = newLength
                        listen.take(from, length)
                        showFit()
                    })
                    addView(listen.view.margins { topMargin = dp(14) })
                    addView(fitRow)
                    if (asksTune) addView(soundTuneRows(fit.tune) {
                        fit = fit.copy(tune = it)
                        listen.tune = it
                    }, fullWidth().apply { topMargin = dp(12) })
                })
            })
            .setPositiveButton(getString(R.string.set), null)
            .setNegativeButton(getString(R.string.cancel), null)
            .setOnDismissListener {
                close()
                onGivenUp()
            }
            .showStyled()
        dialog = asked
        // Set here, it does not close the dialog: the right to read the sound may go with the screen.
        asked.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
            button.isEnabled = false
            listen.hear(false)
            asked.setTitle(getString(R.string.sticker_sound_working))
            inBackground({ StickerSounds.cut(this, sound, from, length)?.copy(fit = fit)?.takeIf(use) }, evenIfGone = true) { cut ->
                // Given up meanwhile.
                if (dialog !== asked) return@inBackground
                asked.setOnDismissListener(null)
                close()
                if (cut == null) refuse() else onSound(cut)
            }
        }
    }

    private fun refuse() {
        Toast.makeText(activity, activity.getString(R.string.sticker_sound_not_read), Toast.LENGTH_LONG).show()
        onGivenUp()
    }

    fun pause() {
        player?.hear(false)
    }

    /** Without a word to the screen, which may be going away. */
    fun close() {
        player?.release()
        player = null
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
    }

    companion object {
        private const val REQ_SOUND = 20

        fun canRecord(context: Context) = Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION).resolveActivity(context.packageManager) != null
    }
}

/** Plays a [sound] over and over, or stops it. */
internal class ListenButton(private val activity: Activity, sound: Uri) {
    private val player = ClipPlayer(activity, sound)
    private var isHeard = false
    private var fromMs = 0
    private var lengthMs = Int.MAX_VALUE
    var tune = SoundTune()
    val view: Button = activity.actionButton(activity.getString(R.string.listen), accent = false) { hear(!isHeard) }

    init {
        player.loudness = { ms -> tune.gainAt(ms.toFloat(), (lengthMs - ms).toFloat()) }
    }

    fun hear(on: Boolean) {
        isHeard = on
        view.text = activity.getString(if (on) R.string.stop else R.string.listen)
        if (on) player.play(fromMs, lengthMs) else player.pause()
    }

    /** Only this part of it. */
    fun take(fromMs: Int, lengthMs: Int) {
        this.fromMs = fromMs
        this.lengthMs = lengthMs
        if (isHeard) hear(true)
    }

    fun release() = player.release()
}

/** How loud a sound is and how it comes and goes, out of the way until it is asked for. */
internal fun Activity.soundTuneRows(tune: SoundTune, onChange: (SoundTune) -> Unit): View = column {
    var current = tune
    fun change(changed: SoundTune) {
        current = changed
        onChange(changed)
    }
    fun fade(ms: Int) = if (ms == 0) getString(R.string.sound_no_fade) else getString(R.string.seconds, ms / 1000f)
    fun show() {
        removeAllViews()
        val rows = listOf(
            slider(R.string.sound_volume, R.string.sound_volume_desc, HeldValue(SoundTune.VOLUMES_PCT.first, SoundTune.VOLUMES_PCT.last, current.volumePct) {
                change(current.copy(volumePct = it))
            }, step = 10, display = { getString(R.string.percent, it) }),
            slider(R.string.sound_fade_in, R.string.sound_fade_in_desc, HeldValue(0, SoundTune.MAX_FADE_MS, current.fadeInMs) {
                change(current.copy(fadeInMs = it))
            }, step = 100, display = ::fade),
            slider(R.string.sound_fade_out, R.string.sound_fade_out_desc, HeldValue(0, SoundTune.MAX_FADE_MS, current.fadeOutMs) {
                change(current.copy(fadeOutMs = it))
            }, step = 100, display = ::fade)
        )
        for (row in rows) addView(row.apply { setPadding(0, dp(12), 0, 0) })
    }
    if (tune == SoundTune()) addView(choiceButton(getString(R.string.sound_tune), picked = false, onClick = ::show), fullWidth(dp(44))) else show()
}

/** What gives way between a sticker that moves for [pictureMs] and a sound of [soundMs]; null if nothing has to. */
internal fun Activity.soundFitRow(pictureMs: Int, soundMs: Int, fit: SoundFit, onPick: (SoundFit) -> Unit): View? {
    if (soundMs == 0 || !SoundFit.differ(pictureMs, soundMs)) return null
    val isLonger = soundMs > pictureMs
    return column {
        setPadding(0, dp(16), 0, 0)
        addView(rowTitle(getString(if (isLonger) R.string.sound_longer else R.string.sound_shorter)))
        addView(rowSubtitle(getString(R.string.sound_lengths, pictureMs / 1000f, soundMs / 1000f), bottomDp = 10))
        addView(
            if (isLonger) choiceButtons(
                listOf(false to getString(R.string.sound_goes_on), true to getString(R.string.sound_cut)), fit.cutsLonger, radiusDp = 20
            ) { onPick(fit.copy(cutsLonger = it)) }
            else choiceButtons(
                listOf(false to getString(R.string.sound_once), true to getString(R.string.sound_again)), fit.repeatsShorter, radiusDp = 20
            ) { onPick(fit.copy(repeatsShorter = it)) }
        )
    }
}
