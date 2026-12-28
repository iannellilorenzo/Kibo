package com.iannox.kibo.keyboard

import kotlin.math.abs

/**
 * The finger a quick swipe up for a letter's corner character may come from, while it is the
 * only one down. Straight is what tells the swipe from a glide to the row above: rows are
 * staggered, so a glide aims half a key aside.
 */
internal class SwipeUpTracker {
    var pointerId = -1
        private set
    var keyIdx = -1
        private set
    var downX = 0f
        private set
    var downY = 0f
        private set
    private var downTime = 0L
    private var maxDx = 0f
    /** Whether the key preview shows the character lifting the finger would type. */
    var previewShown = false

    fun arm(pointerId: Int, keyIdx: Int, x: Float, y: Float, time: Long) {
        this.pointerId = pointerId
        this.keyIdx = keyIdx
        downX = x
        downY = y
        downTime = time
        maxDx = 0f
        previewShown = false
    }

    fun disarm() {
        pointerId = -1
    }

    fun track(finger: FingerMove) {
        // The samples batched in between too: a wobble can fall between frames.
        for (i in 0 until finger.historySize) track(finger.historicalX(i))
        track(finger.x)
    }

    fun track(x: Float) {
        maxDx = maxOf(maxDx, abs(x - downX))
    }

    /** Whether lifting at ([x], [y]) at [time] completes a swipe up off a [keyWidth] x [keyHeight] key. */
    fun completesAt(x: Float, y: Float, time: Long, keyWidth: Int, keyHeight: Int): Boolean {
        val rise = downY - y
        track(x)
        return mayComplete(time, keyWidth) && rise >= keyHeight * 0.6f && rise <= keyHeight * 2.5f
    }

    /** Whether it went straight and quick so far. */
    fun mayComplete(time: Long, keyWidth: Int) = time - downTime <= MAX_MS && maxDx <= keyWidth * 0.35f

    companion object {
        // Longer than this, a swipe up is a slow glide rather than a flick.
        const val MAX_MS = 350L
    }
}
