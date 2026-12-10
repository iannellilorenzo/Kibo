package com.iannox.kibo

import android.os.Handler
import kotlin.math.hypot

/**
 * A finger held on a key: [onHold] runs once it has stayed down for the delay without straying
 * past the slop, and never after it lifted, strayed or was cancelled.
 */
internal class PointerHold(private val handler: Handler, private val onHold: () -> Unit) {
    var pointerId = -1
        private set
    private var downX = 0f
    private var downY = 0f
    private var slopPx = 0f
    private val trigger = Runnable {
        if (pointerId != -1) {
            pointerId = -1
            onHold()
        }
    }

    fun start(pointerId: Int, x: Float, y: Float, delayMs: Long, slopPx: Float) {
        cancel()
        this.pointerId = pointerId
        downX = x
        downY = y
        this.slopPx = slopPx
        handler.postDelayed(trigger, delayMs)
    }

    fun move(pointerId: Int, x: Float, y: Float) {
        if (pointerId == this.pointerId && hypot(x - downX, y - downY) > slopPx) cancel()
    }

    fun release(pointerId: Int) {
        if (pointerId == this.pointerId) cancel()
    }

    fun cancel() {
        pointerId = -1
        handler.removeCallbacks(trigger)
    }
}
