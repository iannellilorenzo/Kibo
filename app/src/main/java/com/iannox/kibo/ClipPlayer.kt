package com.iannox.kibo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import com.iannox.kibo.KiboPrefs.IntValue
import java.io.IOException

/** Plays a part of a video or of a sound over and over, as the sticker made of it will. */
internal class ClipPlayer(context: Context, source: Uri, private val onSize: (Int, Int) -> Unit = { _, _ -> }) {
    private val player = MediaPlayer()
    private val clock = Handler(Looper.getMainLooper())
    private var ready = false
    private var playing = false
    private var released = false
    private var fromMs = 0
    private var lengthMs = Int.MAX_VALUE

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

    fun setSound(on: Boolean) {
        val volume = if (on) 1f else 0f
        if (!released) player.setVolume(volume, volume)
    }

    fun play(fromMs: Int = 0, lengthMs: Int = Int.MAX_VALUE) {
        this.fromMs = fromMs
        this.lengthMs = lengthMs
        playing = true
        if (ready) restart()
    }

    fun pause() {
        playing = false
        clock.removeCallbacksAndMessages(null)
        if (ready) player.pause()
    }

    fun release() {
        clock.removeCallbacksAndMessages(null)
        ready = false
        released = true
        player.release()
    }

    private fun restart() {
        clock.removeCallbacksAndMessages(null)
        player.seekTo(fromMs.toLong(), MediaPlayer.SEEK_CLOSEST)
        player.start()
        clock.postDelayed(::watch, LOOK_MS)
    }

    private fun watch() {
        val played = player.currentPosition - fromMs
        if (!player.isPlaying || played >= lengthMs) restart() else clock.postDelayed(::watch, LOOK_MS)
    }

    private companion object {
        const val LOOK_MS = 40L
    }
}

/** The part of a video a sticker is made of, playing. */
@SuppressLint("ViewConstructor")
internal class ClipView(context: Context, video: Uri) : FrameLayout(context), TextureView.SurfaceTextureListener {
    private val picture = TextureView(context).apply { surfaceTextureListener = this@ClipView }
    /** Cuts away what is not in the sticker. */
    private val frame = FrameLayout(context).apply {
        background = context.roundedBox(context.uiColor(R.color.key_action_bg), 20)
        clipToOutline = true
        addView(picture, LayoutParams(0, 0, Gravity.CENTER))
    }
    private var surface: Surface? = null
    private var wide = 0
    private var tall = 0
    val player = ClipPlayer(context, video) { width, height ->
        wide = width
        tall = height
        post(::place)
    }

    var clip = VideoClip()
        set(value) {
            if (value == field) return
            field = value
            player.setSound(value.withSound)
            play()
            place()
        }

    init {
        addView(frame, LayoutParams(0, 0, Gravity.CENTER))
        play()
    }

    fun play() = player.play(clip.fromMs, clip.lengthMs)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post(::place)
    }

    private fun place() {
        if (wide == 0 || height == 0) return
        val keptWide = if (clip.square) minOf(wide, tall) else wide
        val keptTall = if (clip.square) minOf(wide, tall) else tall
        val scale = minOf(width / keptWide.toFloat(), height / keptTall.toFloat())
        frame.layoutParams = LayoutParams((keptWide * scale).toInt(), (keptTall * scale).toInt(), Gravity.CENTER)
        picture.layoutParams = LayoutParams((wide * scale).toInt(), (tall * scale).toInt(), Gravity.CENTER)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture).also(player::showOn)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        player.showOn(null)
        surface?.release()
        return true
    }
}

/**
 * Where a clip of what lasts [durationMs] starts, and how long it lasts itself: [lengthMs] at first, [maxMs] at
 * most. In tenths of a second.
 */
internal fun Context.clipSliders(durationMs: Int, maxMs: Int, lengthMs: Int, onChange: (fromMs: Int, lengthMs: Int) -> Unit) = column {
    var from = 0
    var length = lengthMs
    val fromValue = HeldValue(0, (durationMs - VideoClip.MIN_MS) / 100 * 100, from) {
        from = it
        onChange(from, length)
    }
    val lengthValue = HeldValue(minOf(VideoClip.MIN_MS, maxMs), maxMs, length) {
        length = it
        onChange(from, length)
    }
    fun seconds(ms: Int) = getString(R.string.seconds, ms / 1000f)
    if (fromValue.max > 0) addView(slider(R.string.clip_from, R.string.clip_from_desc, fromValue, step = 100, display = ::seconds))
    if (lengthValue.max > lengthValue.min) addView(slider(R.string.clip_length, R.string.clip_length_desc, lengthValue, step = 100, display = ::seconds))
    for (i in 0 until childCount) getChildAt(i).setPadding(0, dp(12), 0, 0)
}

/** A number a slider changes that is not a setting. */
private class HeldValue(override val min: Int, max: Int, override val default: Int, private val onChange: (Int) -> Unit) : IntValue {
    override val max = max.coerceAtLeast(min)
    private var value = default

    override fun get(context: Context) = value
    override fun set(context: Context, value: Int) {
        this.value = value
        onChange(value)
    }
}
