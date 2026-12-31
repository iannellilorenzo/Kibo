package com.iannox.kibo.themes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.iannox.kibo.media.Frames
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.ui.Bendable
import com.iannox.kibo.ui.SmallPicture
import com.iannox.kibo.ui.offMainThread
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.orNull

/** [still] filling the keyboard, or what moves in its place, under a veil that keeps what is over it readable. */
internal class PhotoBackdrop(private val context: Context, private val still: Bitmap, look: KeyboardPalette.Photo) : Drawable(), Drawable.Callback, Bendable {
    var look = look
        private set
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var motion: Motion? = null
    /** What [motion] was made for, or is being made for: null if it is neither. */
    private var isForTyping: Boolean? = null
    private val tilt = TiltSensor(context, ::invalidateSelf)
    private var tiltPct = 0

    /** Whether the settings let it move, for as long as it is seen. Kept, as every key asks for the [picture] each time it is drawn. */
    private var isStill = false
    private var bent: Shader? = null
    override val picture: Shader?
        get() {
            // Keys are not drawn again at every frame of it.
            if (!isStill || bounds.isEmpty) return null
            return bent ?: orNull {
                // The graphics card has it, where it can not be drawn from into a picture.
                val readable = still.copy(Bitmap.Config.ARGB_8888, false)
                val sharp = SmallPicture(bounds.width(), bounds.height(), SMALLER) { draw(it, readable) }.bitmap
                // Half as large once more, each point the mean of those around it.
                SmallPicture(bounds.width(), bounds.height(), SMALLER * 2) { it.drawBitmap(sharp, null, Rect(0, 0, bounds.width(), bounds.height()), paint) }.shader
            }.also { bent = it }
        }

    init {
        // The view it goes under tells when it is seen: until then there is nothing to load.
        setVisible(false, false)
    }

    /** The same photo, seen another way. */
    fun change(look: KeyboardPalette.Photo) {
        this.look = look
        bent = null
        updateMotion()
        invalidateSelf()
    }

    /** A finger is on the keyboard: called at each of its moves. */
    fun onTouch() {
        motion?.onTouch()
    }

    /** Starts it or stops it, as the settings and the battery now want. */
    private fun updateMotion() {
        val canMove = isVisible && ThemeMotion.canMove(context)
        tiltPct = ThemeSettings.THEME_TILT_PCT.get(context)
        isStill = tiltPct == 0 && !(ThemeSettings.THEME_MOTION.get(context) && ThemePhotos.moves(context, look.number))
        if (canMove && tiltPct > 0) tilt.start() else tilt.stop()
        val typing = ThemeSettings.THEME_MOTION_TYPING.get(context)
        when {
            !canMove || !ThemeSettings.THEME_MOTION.get(context) -> motion?.stop()
            isForTyping == typing -> motion?.start()
            ThemePhotos.moves(context, look.number) -> load(typing)
        }
    }

    /** The photo stands still until then. */
    private fun load(typing: Boolean) {
        motion?.stop()
        motion = null
        isForTyping = typing
        offMainThread<Motion>({
            if (typing) {
                ThemePhotos.loadFrames(context, look.number)?.let { TypingMotion(it, ::invalidateSelf) }
            } else {
                ThemePhotos.loadMotion(context, look.number)?.let { SteadyMotion(it, this) }
            }
        }) { loaded ->
            // The setting may have changed again.
            if (loaded == null || isForTyping != typing) return@offMainThread
            motion = loaded
            updateMotion()
            invalidateSelf()
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        bent = null
    }

    // Told as the keyboard opens and closes.
    override fun setVisible(visible: Boolean, restart: Boolean) = super.setVisible(visible, restart).also { if (it) updateMotion() }

    override fun draw(canvas: Canvas) = draw(canvas, still)

    private fun draw(canvas: Canvas, still: Bitmap) {
        val motion = motion
        val wide = motion?.width ?: still.width
        val tall = motion?.height ?: still.height
        // As much larger as it takes to follow the phone without showing its edges.
        val room = 1 + TILT_ROOM * tiltPct / 100
        val filling = maxOf(bounds.width() / wide.toFloat(), bounds.height() / tall.toFloat())
        val scale = filling * room
        val saved = canvas.save()
        canvas.clipRect(bounds)
        // One of its sides is as long as the keyboard's, and does not move.
        canvas.translate(
            bounds.left + (bounds.width() - wide * filling) * look.position - wide * (scale - filling) * (1 - tilt.x) / 2,
            bounds.top + (bounds.height() - tall * filling) * look.position - tall * (scale - filling) * (1 + tilt.y) / 2
        )
        canvas.scale(scale, scale)
        if (motion != null) {
            // Where a GIF has nothing to show there is the color of the theme.
            canvas.drawColor(opaque(look.veil))
            // The first frame may not be there yet.
            if (!motion.draw(canvas)) canvas.drawBitmap(still, null, Rect(0, 0, wide, tall), paint)
        } else {
            canvas.drawBitmap(still, 0f, 0f, paint)
        }
        canvas.restoreToCount(saved)
        paint.color = look.veil
        canvas.drawRect(bounds, paint)
        paint.color = Color.BLACK
    }

    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) = scheduleSelf(what, at)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private interface Motion {
        val width: Int
        val height: Int
        fun start()
        fun stop()
        fun onTouch() = Unit

        /** False if there is nothing to show yet. */
        fun draw(canvas: Canvas): Boolean
    }

    /** Goes on by itself, drawn by Android off the main thread. */
    private class SteadyMotion(private val drawable: AnimatedImageDrawable, callback: Callback) : Motion {
        override val width = drawable.intrinsicWidth
        override val height = drawable.intrinsicHeight

        init {
            drawable.callback = callback
            drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            drawable.setBounds(0, 0, width, height)
        }

        override fun start() = drawable.start()
        override fun stop() = drawable.stop()
        override fun draw(canvas: Canvas) = true.also { drawable.draw(canvas) }
    }

    /**
     * Goes on while the user types, and then waits where it is: what [SteadyMotion] plays would start over each time.
     * Frames are made on a thread of their own, for the keys to answer as fast as ever.
     */
    private class TypingMotion(private val picture: MovingPicture, private val onFrame: () -> Unit) : Motion {
        override val width = picture.width
        override val height = picture.height
        private val main = Handler(Looper.getMainLooper())
        private var shown: Bitmap? = null
        /** For [worker] alone, from when a step starts until it is shown. */
        private var next = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private var atMs = 0
        private var isOn = false
        private var isRunning = false
        private var until = 0L

        override fun start() {
            isOn = true
        }

        override fun stop() {
            isOn = false
            until = 0
        }

        override fun onTouch() {
            if (!isOn) return
            until = SystemClock.uptimeMillis() + GOES_ON_MS
            if (isRunning) return
            isRunning = true
            worker.post(::step)
        }

        private fun step() {
            val started = SystemClock.uptimeMillis()
            atMs = (atMs + STEP_MS) % picture.durationMs.coerceAtLeast(1)
            try {
                next.eraseColor(0)
                picture.draw(Canvas(next), atMs)
            } catch (_: Throwable) {
                // Short of memory: it stays still, rather than close the keyboard.
                return
            }
            main.post {
                next = (shown ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)).also { shown = next }
                onFrame()
                isRunning = SystemClock.uptimeMillis() < until
                if (isRunning) worker.postAtTime(::step, started + STEP_MS)
            }
        }

        override fun draw(canvas: Canvas): Boolean {
            canvas.drawBitmap(shown ?: return false, 0f, 0f, SMOOTH)
            return true
        }

        private companion object {
            const val STEP_MS = 50
            const val GOES_ON_MS = 1000L
            val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
            val worker by lazy { Handler(HandlerThread("kibo-backdrop", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper) }
        }
    }

    private companion object {
        const val TILT_ROOM = 0.25f

        /** Enough for what is behind the glass to look a bit out of focus. */
        const val SMALLER = 5
    }
}
