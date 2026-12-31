package com.iannox.kibo.stickers.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import com.iannox.kibo.R
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.slider
import java.io.IOException

/** Plays a part of a video over and over, as the sticker made of it will. */
internal class ClipPlayer(context: Context, source: Uri, private val onSize: (Int, Int) -> Unit) {
    private val player = MediaPlayer()
    private val clock = Handler(Looper.getMainLooper())
    private var ready = false
    private var playing = false
    private var released = false
    private var fromMs = 0
    private var lengthMs = Int.MAX_VALUE
    private var speedPct = 100
    /** How many times it started over. */
    var laps = 0
        private set
    /** How much of the part it has played, at its speed. */
    val playedMs get() = if (ready) (player.currentPosition - fromMs).coerceAtLeast(0) * 100 / speedPct else 0
    private var setSpeedPct = 100
    /** Each time it starts, over again too. */
    var onRound: () -> Unit = {}
    /** How loud it is [playedMs] into a round, 1 for as it is: no player goes over that. */
    var loudness: (playedMs: Int) -> Float = { 1f }
        set(value) {
            field = value
            setVolume()
        }

    init {
        player.setOnVideoSizeChangedListener { _, width, height -> if (width > 0 && height > 0) onSize(width, height) }
        player.setOnPreparedListener {
            ready = true
            if (playing) restart()
        }
        // Left without a listener, an error would count as the end and start it over.
        player.setOnErrorListener { _, _, _ ->
            ready = false
            clock.removeCallbacksAndMessages(null)
            true
        }
        try {
            player.setDataSource(context, source)
            player.prepareAsync()
        } catch (_: IOException) {
            // Making the sticker will say so.
        }
    }

    fun showOn(surface: Surface?) {
        // The view goes away after the screen that held it, and by then the player is gone.
        if (!released) player.setSurface(surface)
    }

    private fun setVolume() {
        if (released) return
        val volume = minOf(loudness(playedMs), 1f)
        player.setVolume(volume, volume)
    }

    fun play(fromMs: Int, lengthMs: Int, speedPct: Int) {
        this.fromMs = fromMs
        this.lengthMs = lengthMs
        this.speedPct = speedPct
        playing = true
        laps = 0
        if (ready) restart()
    }

    fun pause() {
        // One that never started would take it as an error.
        val started = ready && playing
        playing = false
        clock.removeCallbacksAndMessages(null)
        if (started) player.pause()
    }

    /** From the start of the same part. */
    fun resume() = play(fromMs, lengthMs, speedPct)

    fun release() {
        clock.removeCallbacksAndMessages(null)
        ready = false
        released = true
        player.release()
    }

    private fun restart() {
        clock.removeCallbacksAndMessages(null)
        player.seekTo(fromMs.toLong(), MediaPlayer.SEEK_CLOSEST)
        setVolume()
        player.start()
        if (speedPct != setSpeedPct) {
            // Higher too, as the sticker will sound.
            player.playbackParams = PlaybackParams().setSpeed(speedPct / 100f).setPitch(speedPct / 100f)
            setSpeedPct = speedPct
        }
        onRound()
        clock.postDelayed(::watch, LOOK_MS)
    }

    private fun watch() {
        setVolume()
        val played = player.currentPosition - fromMs
        if (!player.isPlaying || played >= lengthMs) {
            laps++
            restart()
        } else clock.postDelayed(::watch, LOOK_MS)
    }

    private companion object {
        const val LOOK_MS = 40L
    }
}

/** The part of a video a sticker is made of, playing: each frame goes to [onFrame], in the same bitmap. */
@SuppressLint("ViewConstructor")
internal class VideoFrames(context: Context, video: Uri, private val onFrame: (Bitmap) -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    private var frame: Bitmap? = null
    private var surface: Surface? = null
    val player = ClipPlayer(context, video) { wide, tall ->
        val scale = minOf(1f, MAX_SIDE_PX / maxOf(wide, tall).toFloat())
        val width = (wide * scale).toInt().coerceAtLeast(1)
        val height = (tall * scale).toInt().coerceAtLeast(1)
        // What shows through never matters: a border can be drawn at once.
        frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
        layoutParams = layoutParams.apply {
            this.width = width
            this.height = height
        }
    }

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture).also(player::showOn)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        frame?.let { onFrame(getBitmap(it)) }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        player.showOn(null)
        surface?.release()
        return true
    }

    private companion object {
        const val MAX_SIDE_PX = 480
    }
}

/**
 * Where a clip of what lasts [durationMs] starts, at [fromMs] at first, and how long it lasts itself: [lengthMs] at
 * first, [maxMs] at most. In tenths of a second.
 */
internal fun Context.clipSliders(durationMs: Int, maxMs: Int, lengthMs: Int, fromMs: Int = 0, onChange: (fromMs: Int, lengthMs: Int) -> Unit) = column {
    var from = fromMs
    var length = lengthMs
    val fromValue = HeldValue(0, (durationMs - StickerClip.MIN_MS) / 100 * 100, from) {
        from = it
        onChange(from, length)
    }
    val lengthValue = HeldValue(minOf(StickerClip.MIN_MS, maxMs), maxMs, length) {
        length = it
        onChange(from, length)
    }
    fun seconds(ms: Int) = getString(R.string.seconds, ms / 1000f)
    if (fromValue.max > 0) addView(slider(R.string.clip_from, R.string.clip_from_desc, fromValue, step = 100, display = ::seconds))
    if (lengthValue.max > lengthValue.min) addView(slider(R.string.clip_length, R.string.clip_length_desc, lengthValue, step = 100, display = ::seconds))
    for (i in 0 until childCount) getChildAt(i).setPadding(0, dp(12), 0, 0)
}
