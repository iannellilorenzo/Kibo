package com.iannox.kibo.ui

import android.os.Handler
import kotlin.math.hypot

/** Runs a task later: a [Handler], which host tests do not have. */
internal interface Timer {
    /** Runs [task] once after [delayMs], instead of any run of it still to come. */
    fun start(task: Runnable, delayMs: Long)
    fun cancel(task: Runnable)
}

internal class HandlerTimer(private val handler: Handler) : Timer {
    override fun start(task: Runnable, delayMs: Long) {
        handler.removeCallbacks(task)
        handler.postDelayed(task, delayMs)
    }

    override fun cancel(task: Runnable) = handler.removeCallbacks(task)
}

/**
 * A finger held on a key: [onHold] runs once it has stayed down for the delay without straying
 * past the slop, and never after it lifted, strayed or was cancelled.
 */
internal class PointerHold(private val timer: Timer, private val onHold: () -> Unit) {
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
        timer.start(trigger, delayMs)
    }

    fun move(pointerId: Int, x: Float, y: Float) {
        if (pointerId == this.pointerId && hypot(x - downX, y - downY) > slopPx) cancel()
    }

    fun release(pointerId: Int) {
        if (pointerId == this.pointerId) cancel()
    }

    fun cancel() {
        pointerId = -1
        timer.cancel(trigger)
    }
}
