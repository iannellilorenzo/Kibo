package com.iannox.kibo.stickers

import android.content.Context

/** Lets the sound of a sticker held in the panel be heard once, just as it would be sent. [onChange] follows its start and its end. */
internal class HeldSound(private val context: Context, private val onNotRead: () -> Unit, private val onChange: () -> Unit) {
    private var player: HeardPlayer? = null

    /** The one being heard. */
    var sticker: String? = null
        private set

    fun play(name: String) {
        player?.release()
        sticker = name
        player = HeardPlayer().apply {
            prepare({ StickerSounds.readWhole(context, StickerSounds.of(Stickers.file(context, name))) }) { isThere ->
                if (isThere) return@prepare play(repeats = false, onEnd = ::stop)
                stop()
                onNotRead()
            }
        }
        onChange()
    }

    fun stop() {
        if (sticker == null) return
        player?.release()
        player = null
        sticker = null
        onChange()
    }
}
