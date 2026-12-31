package com.iannox.kibo.ui

import android.view.MotionEvent
import kotlin.math.hypot

/** Tells how a finger drags something, and how two make it larger: by how much, how many times, and around what point. */
internal class PinchDrag(private val onMove: (dx: Float, dy: Float, factor: Float, focusX: Float, focusY: Float) -> Unit) {
    private var fingers = 0
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 1f

    fun onTouch(event: MotionEvent) {
        // The one that lifts is still counted.
        val lifted = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        val down = (0 until event.pointerCount).filter { it != lifted }.take(2)
        val x = down.map(event::getX).average().toFloat()
        val y = down.map(event::getY).average().toFloat()
        val span = if (down.size == 2) span(event, down[0], down[1]) else 1f
        // With a finger more or less the middle of them jumps, which moves nothing.
        if (event.actionMasked == MotionEvent.ACTION_MOVE && down.size == fingers) onMove(x - lastX, y - lastY, span / lastSpan, lastX, lastY)
        fingers = down.size
        lastX = x
        lastY = y
        lastSpan = span
    }

    private fun span(event: MotionEvent, one: Int, other: Int) =
        hypot(event.getX(other) - event.getX(one), event.getY(other) - event.getY(one)).coerceAtLeast(1f)
}
