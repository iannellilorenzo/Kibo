package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.net.Uri
import com.iannox.kibo.clipboard.askClip
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.ui.inBackground

/** Asks which part of a video to take. */
internal class VideoPart(private val activity: Activity, private val onOpen: () -> Unit, private val onClose: () -> Unit) {
    /** What the video being asked about plays in. */
    private var player: ClipPlayer? = null
    private var onScreen = false

    val isAsking get() = player != null

    /** At first as in [first]. */
    fun ask(video: Uri, title: Int, first: StickerClip, onPick: (StickerClip) -> Unit) =
        activity.inBackground({ durationMs(activity, video, "video/") }) { length ->
            // Its button may be touched twice before the question comes up.
            if (isAsking) return@inBackground
            if (length == null || length <= 0) return@inBackground activity.tellNotRead()
            onOpen()
            val asked = activity.askClip(video, length, title, first, onClose = {
                player = null
                onClose()
            }, onPick)
            player = asked
            if (!onScreen) asked.pause()
        }

    fun pause() {
        onScreen = false
        player?.pause()
    }

    fun resume() {
        onScreen = true
        player?.resume()
    }

    fun release() {
        player?.release()
    }
}
