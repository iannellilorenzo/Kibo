package com.iannox.kibo

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot

/** A glide as [KeyTouches] follows it; host tests replace it. */
internal interface GlideGesture {
    /** The finger being tracked, or -1. */
    val pointerId: Int

    /** True once the finger left its starting key's slop: from then on it is a glide, not a tap. */
    val isActive: Boolean

    /** Whether the first key's letter was already typed when the finger went down. */
    val initialCharCommitted: Boolean

    fun arm(pointerId: Int, x: Float, y: Float, initialCharCommitted: Boolean, startShift: Int)
    fun passedSlop(x: Float, y: Float, slopPx: Float): Boolean
    fun start(prevWord: String)
    fun addSamples(finger: FingerMove)

    /** Ends the gesture. The stroke to decode, or null when the finger never left its key. */
    fun finish(): GlideTracker.Stroke?
    fun cancel()
}

/**
 * One finger's glide over the letter keys: its samples, the live decode while it moves and the
 * trail it leaves. [KeyTouches] decides which touches may glide.
 */
internal class GlideTracker(
    private val view: View,
    private val onLiveCandidates: (words: List<String>, initialCharCommitted: Boolean, startShift: Int) -> Unit
) : GlideGesture {
    /** A finished glide, normalized to the keyboard, for its final decode. */
    class Stroke(
        val xs: FloatArray,
        val ys: FloatArray,
        val prevWord: String,
        val initialCharCommitted: Boolean,
        val startShift: Int
    )

    var trailEnabled = true
    var trailStyle = KiboPrefs.GLIDE_TRAIL_STYLE_TAPERED
    var trailColor = KiboPrefs.DEFAULT_GLIDE_TRAIL_COLOR
    var trailWidthScale = 1f

    override var pointerId = -1
        private set

    override var isActive = false
        private set

    override var initialCharCommitted = false
        private set

    private var downX = 0f
    private var downY = 0f
    private var startShift = KrustBridge.SHIFT_OFF
    private var prevWord = ""
    private var lastLiveDecodeMs = 0L
    private val decodeGen = AtomicInteger(0)

    private val rawXs = SampleBuffer(128)
    private val rawYs = SampleBuffer(128)
    private val normXs = SampleBuffer(128)
    private val normYs = SampleBuffer(128)

    private val handler = Handler(Looper.getMainLooper())
    private var trailAlpha = 0f
    private val trailPath = Path()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val smoothStrokePx = 4.5f * view.resources.displayMetrics.density
    private val fadeStep = object : Runnable {
        override fun run() {
            if (trailAlpha <= 0.04f) {
                clearTrail()
                return
            }
            trailAlpha = (trailAlpha - 0.14f).coerceAtLeast(0f)
            view.invalidate()
            handler.postDelayed(this, 16L)
        }
    }

    override fun arm(pointerId: Int, x: Float, y: Float, initialCharCommitted: Boolean, startShift: Int) {
        handler.removeCallbacks(fadeStep)
        this.pointerId = pointerId
        this.initialCharCommitted = initialCharCommitted
        this.startShift = startShift
        downX = x
        downY = y
        isActive = false
        rawXs.clear()
        rawYs.clear()
        normXs.clear()
        normYs.clear()
        addPoint(x, y)
    }

    override fun passedSlop(x: Float, y: Float, slopPx: Float): Boolean = !isActive && hypot(x - downX, y - downY) > slopPx

    override fun start(prevWord: String) {
        this.prevWord = prevWord
        isActive = true
        trailAlpha = 1f
    }

    /** Decodes what is there so far, too, at most every 45 ms. */
    override fun addSamples(finger: FingerMove) {
        // Android batches touch samples per frame; on fast swipes the in-between ones carry the
        // corners the decoder needs.
        for (h in 0 until finger.historySize) {
            addPoint(finger.historicalX(h), finger.historicalY(h))
        }
        addPoint(finger.x, finger.y)
        if (trailEnabled) view.invalidate()

        val now = SystemClock.uptimeMillis()
        if (now - lastLiveDecodeMs < 45L || normXs.size < 4) return
        lastLiveDecodeMs = now
        val xs = normXs.toFloatArray()
        val ys = normYs.toFloatArray()
        val word = prevWord
        val hadInitial = initialCharCommitted
        val shift = startShift
        val gen = decodeGen.incrementAndGet()
        decodeExecutor.execute {
            if (decodeGen.get() != gen) return@execute
            val live = decode(xs, ys, word)
            if (live.isEmpty() || decodeGen.get() != gen) return@execute
            handler.post {
                if (isActive && decodeGen.get() == gen) onLiveCandidates(live, hadInitial, shift)
            }
        }
    }

    override fun finish(): Stroke? {
        val stroke = if (isActive) {
            Stroke(normXs.toFloatArray(), normYs.toFloatArray(), prevWord, initialCharCommitted, startShift)
        } else {
            null
        }
        reset(fadeOut = isActive)
        return stroke
    }

    override fun cancel() = reset(fadeOut = false)

    private fun reset(fadeOut: Boolean) {
        decodeGen.incrementAndGet()
        pointerId = -1
        isActive = false
        initialCharCommitted = false
        normXs.clear()
        normYs.clear()
        handler.removeCallbacks(fadeStep)
        if (fadeOut && trailEnabled && rawXs.size >= 2) {
            trailAlpha = 1f
            handler.postDelayed(fadeStep, 30L)
        } else {
            clearTrail()
        }
    }

    private fun clearTrail() {
        trailAlpha = 0f
        rawXs.clear()
        rawYs.clear()
        view.invalidate()
    }

    private fun addPoint(x: Float, y: Float) {
        rawXs.add(x)
        rawYs.add(y)
        normXs.add((x / view.width.toFloat()).coerceIn(0f, 1f))
        normYs.add((y / view.height.toFloat()).coerceIn(0f, 1f))
    }

    /** The last points of the trail, fading as the gesture ends. */
    fun draw(canvas: Canvas) {
        val totalPts = rawXs.size
        if (!trailEnabled || trailAlpha <= 0f || totalPts < 2) return

        val rgb = trailColor and 0x00FFFFFF
        val startIdx = (totalPts - TRAIL_TAIL_POINTS).coerceAtLeast(0)

        if (trailStyle == KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH) {
            // Quadratic segments through the midpoints keep the stroke C1-continuous
            // even at the coarse touch sampling rate of fast swipes.
            val lastIdx = totalPts - 1
            trailPath.rewind()
            trailPath.moveTo(rawXs[startIdx], rawYs[startIdx])
            for (i in (startIdx + 1) until lastIdx) {
                trailPath.quadTo(rawXs[i], rawYs[i], (rawXs[i] + rawXs[i + 1]) * 0.5f, (rawYs[i] + rawYs[i + 1]) * 0.5f)
            }
            trailPath.lineTo(rawXs[lastIdx], rawYs[lastIdx])
            trailPaint.strokeWidth = smoothStrokePx * trailWidthScale
            trailPaint.color = rgb or ((trailAlpha * 210f).toInt().coerceIn(0, 255) shl 24)
            canvas.drawPath(trailPath, trailPaint)
            return
        }

        val span = (totalPts - 1 - startIdx).coerceAtLeast(1)
        val maxStroke = view.dp(7).toFloat() * (0.45f + 0.55f * trailAlpha) * trailWidthScale
        val minStroke = view.dp(1).toFloat() * trailWidthScale
        for (i in (startIdx + 1) until totalPts) {
            val t = (i - startIdx).toFloat() / span.toFloat()
            val eased = t * t
            val alphaInt = (trailAlpha * (35f + 175f * eased)).toInt().coerceIn(0, 255)
            trailPaint.color = rgb or (alphaInt shl 24)
            trailPaint.strokeWidth = minStroke + (maxStroke - minStroke) * t
            canvas.drawLine(rawXs[i - 1], rawYs[i - 1], rawXs[i], rawYs[i], trailPaint)
        }
    }

    companion object {
        private const val TRAIL_TAIL_POINTS = 26

        // Shared by every keyboard view: the service builds a new one on each onCreateInputView, and a
        // thread per view would outlive it.
        private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "KiboGlideDecode").apply { isDaemon = true }
        }

        fun decode(xs: FloatArray, ys: FloatArray, prevWord: String): List<String> =
            KrustBridge.safeDecodeGlide(xs, ys, prevWord, maxResults = 3).filter { it.isNotBlank() }
    }
}
