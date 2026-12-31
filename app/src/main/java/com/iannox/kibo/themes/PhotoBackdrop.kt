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
import android.view.View
import com.iannox.kibo.media.Frames
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.ui.Bendable
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.SmallPicture
import com.iannox.kibo.ui.offMainThread
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.relight
import kotlin.math.roundToInt

/** A [still] picture filling the keyboard, or what moves in its place, under a veil that keeps what is over it readable. */
internal class PhotoBackdrop(
    private val context: Context, private val still: Bitmap, look: KeyboardPalette.Photo, private var isUnderGlass: Boolean
) : Drawable(), Drawable.Callback, Bendable {
    var look = look
        private set
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var motion: Motion? = null
    /** What [motion] was made for, or is being made for: null if it is neither. */
    private var madeFor: Use? = null
    private val tilt = TiltSensor(context, ::onMoved)
    private var tiltPct = 0
    private var small: SmallPicture? = null
    /** Read off the main thread too, where each moment of what moves is made ready for the glass. */
    @Volatile
    private var frostPct = BoxLook.FROST_PCT
    override var pageX = 0f
        private set
    override var pageY = 0f
        private set

    override fun picture(frostPct: Int): Shader? {
        if (!isUnderGlass || bounds.isEmpty) return null
        this.frostPct = frostPct
        val sharp = motion?.small ?: small ?: orNull {
            // The graphics card has the photo, where it can not be drawn from into a picture.
            val readable = motion?.shown ?: still.copy(Bitmap.Config.ARGB_8888, false)
            // Smooth however much smaller it is drawn, for clear glass.
            readable.setHasMipMap(true)
            shrunk(readable, placeOf(motion), SMALLER)
        }.also { small = it }
        return sharp?.shader(frostPct)
    }

    /** All there is to see of a [frame] however the phone leans, drawn [into] one of the same size if there is one. */
    private fun shrunk(frame: Bitmap, place: Place, smaller: Int, into: SmallPicture? = null): SmallPicture {
        // Not the one the main thread draws with, as this runs off it too.
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val veil = look.veil
        fun draw(canvas: Canvas) {
            canvas.drawColor(opaque(veil))
            val saved = canvas.save()
            canvas.translate(place.roomX + place.left, place.roomY + place.top)
            canvas.scale(place.scale, place.scale)
            canvas.drawBitmap(frame, null, Rect(0, 0, place.wide, place.tall), paint)
            canvas.restoreToCount(saved)
            canvas.drawColor(veil)
        }
        val width = (bounds.width() + place.roomX * 2).roundToInt()
        val height = (bounds.height() + place.roomY * 2).roundToInt()
        val reused = into?.takeIf { it.width == width && it.height == height } ?: return SmallPicture(width, height, smaller, ::draw)
        reused.redraw(::draw)
        return reused
    }

    /** What is drawn on glass does not know that what is behind it moves. */
    private fun onMoved() {
        invalidateSelf()
        if (isUnderGlass) (callback as? View)?.relight()
    }

    init {
        // The view it goes under tells when it is seen: until then there is nothing to load.
        setVisible(false, false)
    }

    /** The same photo, seen another way. */
    fun change(look: KeyboardPalette.Photo, isUnderGlass: Boolean) {
        this.look = look
        this.isUnderGlass = isUnderGlass
        forgetSmall()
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
        val goesTo = ThemeSettings.THEME_TILT_PCT.get(context)
        if (goesTo != tiltPct) forgetSmall()
        tiltPct = goesTo
        if (canMove && tiltPct > 0) tilt.start() else tilt.stop()
        val use = Use(ThemeSettings.THEME_MOTION_TYPING.get(context), isUnderGlass)
        when {
            !canMove || !ThemeSettings.THEME_MOTION.get(context) -> motion?.stop()
            madeFor == use -> motion?.start()
            look.picture.moves(context) -> load(use)
        }
    }

    /** The photo stands still until then. */
    private fun load(use: Use) {
        motion?.stop()
        motion = null
        madeFor = use
        offMainThread<Motion>({
            val steady = if (use.isForTyping || use.isUnderGlass) null else look.picture.steady(context)
            steady?.let { SteadyMotion(it, this) } ?: look.picture.frames(context)?.let {
                FrameMotion(it, goesOn = !use.isForTyping, if (use.isUnderGlass) ::shrunkMoment else null, ::onMoved)
            }
        }) { loaded ->
            // The setting may have changed again.
            if (loaded == null || madeFor !== use) return@offMainThread
            motion = loaded
            small = null
            updateMotion()
            invalidateSelf()
        }
    }

    private fun shrunkMoment(frame: Bitmap, into: SmallPicture?): SmallPicture? {
        if (bounds.isEmpty) return null
        return orNull {
            // Blurred here too: all that is left for the main thread is to show it.
            shrunk(frame, Place(frame.width, frame.height), SMALLER_MOVING, into).also { it.shader(frostPct) }
        }
    }

    override fun onBoundsChange(bounds: Rect) = forgetSmall()

    /** The next key to be drawn makes it anew, of the moment on show if it stands still in the middle. */
    private fun forgetSmall() {
        small = null
        motion?.forgetSmall()
    }

    // Told as the keyboard opens and closes.
    override fun setVisible(visible: Boolean, restart: Boolean) = super.setVisible(visible, restart).also { if (it) updateMotion() }

    /** How a picture this large fills the keyboard, while the phone leans to no side. */
    private inner class Place(val wide: Int, val tall: Int) {
        private val filling = look.place.scale(wide, tall, bounds.width(), bounds.height())
        /** As much larger as it takes to follow the phone without showing its edges. */
        val scale = filling * (1 + TILT_ROOM * tiltPct / 100)
        /** How far it can go each way. */
        val roomX = wide * (scale - filling) / 2
        val roomY = tall * (scale - filling) / 2
        val left = bounds.left + (bounds.width() - wide * filling) * look.place.x - roomX
        val top = bounds.top + (bounds.height() - tall * filling) * look.place.y - roomY
    }

    /** Where it would be after fingers moved it so. */
    fun moved(dx: Float, dy: Float, factor: Float, focusX: Float, focusY: Float) =
        look.place.moved(motion?.width ?: still.width, motion?.height ?: still.height, bounds.width(), bounds.height(), dx, dy, factor, focusX, focusY)

    private fun placeOf(motion: Motion?) = Place(motion?.width ?: still.width, motion?.height ?: still.height)

    override fun draw(canvas: Canvas) {
        val motion = motion
        val place = placeOf(motion)
        val x = place.roomX * tilt.x
        val y = -place.roomY * tilt.y
        // The keys are drawn after it.
        pageX = place.roomX - x
        pageY = place.roomY - y
        val saved = canvas.save()
        canvas.clipRect(bounds)
        canvas.translate(place.left + x, place.top + y)
        canvas.scale(place.scale, place.scale)
        if (motion != null) {
            // Where a GIF has nothing to show there is the color of the theme.
            canvas.drawColor(opaque(look.veil))
            // The first frame may not be there yet.
            if (!motion.draw(canvas)) canvas.drawBitmap(still, null, Rect(0, 0, place.wide, place.tall), paint)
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

    /** Android draws what goes on by itself without telling how each moment of it looks, which glass has to know. */
    private data class Use(val isForTyping: Boolean, val isUnderGlass: Boolean)

    private interface Motion {
        val width: Int
        val height: Int
        /** The moment on show, for glass to bend. */
        val small: SmallPicture? get() = null
        val shown: Bitmap? get() = null
        fun start()
        fun stop()
        fun onTouch() = Unit
        fun forgetSmall() = Unit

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
     * Goes on while the user types, and then waits where it is: what [SteadyMotion] plays would start over each time. Or [always][goesOn],
     * if each moment has to be [shrunk][shrink] as well.
     * Frames are made on a thread of their own, for the keys to answer as fast as ever.
     */
    private class FrameMotion(
        private val picture: MovingPicture, private val goesOn: Boolean, private val shrink: ((Bitmap, SmallPicture?) -> SmallPicture?)?,
        private val onFrame: () -> Unit
    ) : Motion {
        override val width = picture.width
        override val height = picture.height
        private val main = Handler(Looper.getMainLooper())
        override var shown: Bitmap? = null
            private set
        /** For [worker] alone, from when a step starts until it is shown. */
        private var next = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private var nextSmall: SmallPicture? = null
        override var small: SmallPicture? = null
            private set
        private var atMs = 0
        private var isOn = false
        private var isRunning = false
        private var until = 0L

        override fun start() {
            isOn = true
            if (goesOn) run()
        }

        override fun stop() {
            isOn = false
            until = 0
        }

        override fun forgetSmall() {
            small = null
        }

        override fun onTouch() {
            if (!isOn) return
            until = SystemClock.uptimeMillis() + GOES_ON_MS
            run()
        }

        private fun run() {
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
                if (shrink != null) nextSmall = shrink(next, nextSmall)
            } catch (_: Throwable) {
                // Short of memory: it stays still, rather than close the keyboard.
                return
            }
            main.post {
                next = (shown ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)).also { shown = next }
                nextSmall = small.also { small = nextSmall }
                onFrame()
                isRunning = isOn && goesOn || SystemClock.uptimeMillis() < until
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

        /** Little enough for the photo to look sharp through clear glass. */
        const val SMALLER = 3
        /** Less will do for what does not stay, and is made twenty times a second. */
        const val SMALLER_MOVING = 5
    }
}
