package com.iannox.kibo.stickers

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.iannox.kibo.stickers.StickerSound.Heard
import com.iannox.kibo.ui.orNull
import java.util.concurrent.Executors

/**
 * Plays a sound just as the sticker will have it. Android's own players would smooth one made too loud for a clean
 * sound, which is what some stickers are for.
 */
internal class HeardPlayer {
    private var heard: Heard? = null
    private var turn: Turn? = null
    @Volatile private var asked = 0
    private var isReleased = false
    val isPlaying get() = turn != null

    /**
     * Has [make], off the main thread, find what to play from now on: what is playing goes on from the same moment of it.
     * [onReady] is told whether there is something to hear, unless another was asked for or it was paused meanwhile.
     */
    fun prepare(make: () -> Heard?, onReady: (Boolean) -> Unit = {}) {
        val mine = ++asked
        maker.execute {
            // Of all those a slider asks for as it moves, only the last matters.
            if (mine != asked) return@execute
            val made = orNull(make)
            mainThread.post {
                if (mine != asked || isReleased) return@post
                heard = made
                turn?.heard = made
                onReady(made != null)
            }
        }
    }

    /** From the start, over and over if it [repeats]. */
    fun play(repeats: Boolean = true) {
        turn?.isOver = true
        turn = heard?.let { Turn(it, repeats).apply { start() } }
    }

    fun pause() {
        asked++
        turn?.isOver = true
        turn = null
    }

    fun release() {
        pause()
        isReleased = true
        heard = null
    }

    private class Turn(heard: Heard, private val repeats: Boolean) : Thread("kibo-heard") {
        @Volatile var heard: Heard? = heard
        @Volatile var isOver = false

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            orNull(::play)
        }

        private fun play() {
            val track = open()
            try {
                track.play()
                val chunk = ShortArray(CHUNK * 2)
                var at = 0
                while (!isOver) {
                    val heard = heard ?: break
                    val count = heard.samples.size / heard.channels
                    if (at >= count) {
                        if (!repeats || count == 0) break
                        at = 0
                    }
                    val taken = minOf(CHUNK, count - at)
                    for (i in 0 until taken) for (channel in 0..1) {
                        chunk[i * 2 + channel] = heard.samples[(at + i) * heard.channels + channel % heard.channels]
                    }
                    if (track.write(chunk, 0, taken * 2) < 0) break
                    at += taken
                }
                // Told to stop, it would first play all it was given.
                if (isOver) track.pause() else track.stop()
            } finally {
                track.release()
            }
        }

        private fun open(): AudioTrack {
            val least = AudioTrack.getMinBufferSize(StickerSound.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            return AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(StickerSound.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
                )
                .setBufferSizeInBytes(maxOf(least, CHUNK * 4))
                .build()
        }
    }

    private companion object {
        /** About 20 ms. */
        const val CHUNK = 882
        val mainThread = Handler(Looper.getMainLooper())
        val maker = Executors.newSingleThreadExecutor { work -> Thread(work, "kibo-sounds").apply { isDaemon = true } }
    }
}
