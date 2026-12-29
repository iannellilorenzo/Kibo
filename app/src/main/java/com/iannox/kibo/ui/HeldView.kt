package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * Runs [action], which tells whether it did anything, once a finger stayed on this view for [delayMs]: Android's
 * own long press waits as long on every view. It is still one to a screen reader. [follow] is given each touch
 * first, and tells whether it took it.
 */
internal fun View.onHeld(delayMs: Long, follow: (MotionEvent) -> Boolean = { false }, action: () -> Boolean) {
    val holding = Holding(this, delayMs, follow, action)
    setOnTouchListener(holding)
    // Android's own may come first: to a finger, only the one timed here counts.
    setOnLongClickListener { !holding.isTouched && action() }
}

/** Lifting the finger is then no tap. */
internal fun View.cancelTap() {
    val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
    onTouchEvent(cancel)
    cancel.recycle()
}

private class Holding(
    private val view: View,
    private val delayMs: Long,
    private val follow: (MotionEvent) -> Boolean,
    private val action: () -> Boolean
) : View.OnTouchListener {
    var isTouched = false
        private set
    private var done = false
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop

    private val trigger = Runnable {
        if (!action()) return@Runnable
        done = true
        view.cancelTap()
    }

    @SuppressLint("ClickableViewAccessibility") // Taps stay the view's own.
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouched = true
                done = false
                view.postDelayed(trigger, delayMs)
            }
            MotionEvent.ACTION_MOVE -> if (!isOver(event)) stop()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTouched = false
                stop()
            }
        }
        val taken = follow(event)
        if (taken) stop()
        return taken || done
    }

    private fun isOver(event: MotionEvent) =
        event.x > -slop && event.y > -slop && event.x < view.width + slop && event.y < view.height + slop

    private fun stop() {
        view.removeCallbacks(trigger)
    }
}
