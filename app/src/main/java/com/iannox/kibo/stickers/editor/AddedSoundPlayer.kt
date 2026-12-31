package com.iannox.kibo.stickers.editor

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.iannox.kibo.stickers.StickerProjects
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
    private var player: ClipPlayer? = null
    private var file: File? = null
    private var played: Any? = null

    private val sound: StickerProjects.Sound? get() = draft.added?.takeIf { draft.clip.withSound }

    /** What is heard changes with these. */
    private val asked get() = sound?.let { Triple(it, draft.clip, draft.lastsMs) }

    /** From the start. False if there is nothing to hear. */
    fun play(): Boolean {
        pause()
        played = asked
        val sound = sound
        val file = sound?.file
        if (file != this.file) release()
        if (file == null || !canPlay()) return false
        this.file = file
        val player = player ?: ClipPlayer(context, Uri.fromFile(file)).also { player = it }
        val pictureMs = draft.lastsMs ?: 0
        val lastsMs = sound.fit.lastsMs(pictureMs, sound.lengthMs, draft.clip.stepMs)
        fun round() {
            restartPicture()
            player.play(repeats = sound.fit.repeatsShorter && sound.lengthMs < pictureMs)
            clock.postDelayed(::round, lastsMs.toLong())
        }
        round()
        return true
    }

    /** After a change of [draft]. */
    fun follow() {
        if (asked != played) play()
    }

    fun pause() {
        clock.removeCallbacksAndMessages(null)
        player?.pause()
        played = null
    }

    fun release() {
        clock.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        file = null
    }
}
