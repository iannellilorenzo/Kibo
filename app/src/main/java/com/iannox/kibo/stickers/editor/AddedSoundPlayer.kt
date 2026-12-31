package com.iannox.kibo.stickers.editor

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.iannox.kibo.stickers.HeardPlayer
import com.iannox.kibo.stickers.SoundTune
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.StickerSound
import com.iannox.kibo.stickers.StickerSounds
import java.io.File

/** Plays the sound added to a sticker along with its preview, each for as long as it will in the sticker. */
internal class AddedSoundPlayer(
    private val context: Context,
    private val draft: StickerDraft,
    private val canPlay: () -> Boolean,
    /** Begins what moves again. */
    private val restartPicture: () -> Unit
) {
    private val clock = Handler(Looper.getMainLooper())
    private val player = HeardPlayer()
    private var read: Pair<File, StickerSound.Heard?>? = null
    private var played: Any? = null
    private var tune: SoundTune? = null
    private var isGoing = false

    private val sound: StickerProjects.Sound? get() = draft.added?.takeIf { draft.clip.withSound }

    /** It starts over with these: how loud it is changes as it plays. */
    private val asked get() = sound?.let { listOf(it.file, it.fit.cutsLonger, it.fit.repeatsShorter, draft.clip.copy(tune = SoundTune()), draft.lastsMs) }

    /** From the start. False if there is nothing to hear. */
    fun play(): Boolean {
        pause()
        played = asked
        val sound = sound
        val file = sound?.file
        if (file == null || !canPlay()) return false
        prepare(sound, file)
        return true
    }

    /** Begins once ready, unless it already did: changed before that, only the last one asked for ever is. */
    private fun prepare(sound: StickerProjects.Sound, file: File) {
        tune = sound.fit.tune
        val pictureMs = draft.lastsMs ?: 0
        val stepMs = draft.clip.stepMs
        player.prepare({
            val heard = (read?.takeIf { it.first == file } ?: (file to StickerSounds.readWhole(context, file)).also { read = it }).second
            heard?.let { StickerSound.whole(it, sound.fit, pictureMs, stepMs) }
        }) {
            if (isGoing) return@prepare
            isGoing = true
            round(sound.fit.lastsMs(pictureMs, sound.lengthMs, stepMs))
        }
    }

    private fun round(lastsMs: Int) {
        restartPicture()
        player.play(repeats = false)
        clock.postDelayed({ round(lastsMs) }, lastsMs.toLong())
    }

    /** After a change of [draft]. */
    fun follow() {
        if (asked != played) {
            play()
            return
        }
        val sound = sound ?: return
        if (sound.fit.tune != tune && canPlay()) prepare(sound, sound.file ?: return)
    }

    fun pause() {
        clock.removeCallbacksAndMessages(null)
        player.pause()
        played = null
        isGoing = false
    }

    fun release() {
        clock.removeCallbacksAndMessages(null)
        player.release()
    }
}
