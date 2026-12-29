package com.iannox.kibo.keyboard

import kotlin.math.abs

/** A finger sliding from the undo button, with the text going back as it moves left and coming forward as it moves right. */
internal class UndoSlide(private val stepPx: Float, private val slopPx: Float, private val edgePx: Float) {
    var isActive = false
        private set
    private var isOver = true
    private var downX = 0f
    private var downY = 0f
    private var x = 0f

    /** Where the last step was made. */
    private var steppedAt = 0f

    fun start(x: Float, y: Float) {
        isActive = false
        isOver = false
        downX = x
        downY = y
        this.x = x
    }

    /** Whether the finger slides, from now on or already. */
    fun follows(x: Float, y: Float): Boolean {
        if (isOver) return false
        this.x = x
        if (!isActive && abs(x - downX) > slopPx && abs(x - downX) > abs(y - downY)) {
            isActive = true
            steppedAt = downX
        }
        return isActive
    }

    /** How many steps to undo since the last time, or to redo if negative. */
    fun takeSteps(): Int {
        val steps = ((steppedAt - x) / stepPx).toInt()
        steppedAt -= steps * stepPx
        return steps
    }

    /**
     * The step that goes on by itself with the finger at the end of a screen [width] wide, as [takeSteps] tells it,
     * or 0: the button may be too close to that end for more.
     */
    fun stepAtEdge(width: Int): Int = when {
        !isActive -> 0
        x < edgePx && x < downX -> 1
        x > width - edgePx && x > downX -> -1
        else -> 0
    }

    fun end() {
        isActive = false
        isOver = true
    }
}
