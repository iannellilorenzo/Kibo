package com.iannox.kibo.stickers.design

import com.iannox.kibo.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** The way a [StickerLayer] goes while it is seen, to [x] and [y]: fractions of the sides of the sticker, as those it starts from. */
internal data class Travel(
    val x: Float,
    val y: Float,
    val way: Way = Way.STRAIGHT,
    /** Of a curve: 0 for a straight one, less to bend downward. */
    val bendPct: Int = 50,
    val bounces: Int = 3,
    /** Of the time the layer is seen for; then it stays there. */
    val takesPct: Int = 100,
    /** Whether it comes back in the same time. */
    val returns: Boolean = false
) {
    enum class Way(val label: Int) {
        STRAIGHT(R.string.travel_straight),
        CURVED(R.string.travel_curved),
        BOUNCING(R.string.travel_bouncing)
    }

    /** Between two points in pixels, once [passed] of the time the layer is seen for is gone. */
    fun at(passed: Float, start: Pair<Float, Float>, end: Pair<Float, Float>): Pair<Float, Float> {
        val taken = minOf(passed * 100 / takesPct, 1f)
        val gone = if (!returns) taken else if (taken <= 0.5f) 2 * taken else 2 - 2 * taken
        val (startX, startY) = start
        val (endX, endY) = end
        val across = endX - startX
        val down = endY - startY
        val far = hypot(across, down)
        if (way == Way.BOUNCING) {
            // Dropped from up there, or else jumping all the way.
            val falls = down > abs(across) / 2
            val height = height(gone, falls)
            return startX + across * gone to if (falls) endY - height * down else startY + down * gone - height * far * 0.35f
        }
        // Slow as it leaves and as it arrives.
        val along = gone * gone * (3 - 2 * gone)
        val bend = if (way == Way.CURVED && far > 0) sin(PI.toFloat() * along) * bendPct / 100 * 0.6f else 0f
        // Up, whichever side it goes to.
        val side = if (across < 0) -1 else 1
        return startX + across * along + side * down * bend to startY + down * along - side * across * bend
    }

    /** Of something that bounces, over where it lands, once [gone] of the way: each time it goes less far up, and for less. */
    private fun height(gone: Float, falls: Boolean): Float {
        val fall = if (falls) 1f else 0f
        val first = if (falls) LOSS else 1f
        var time = fall
        var size = first
        repeat(bounces) {
            time += 2 * size
            size *= LOSS
        }
        var left = gone * time
        if (left < fall) return 1 - left * left
        left -= fall
        size = first
        repeat(bounces) {
            val part = left / (2 * size)
            if (part < 1) return size * size * 4 * part * (1 - part)
            left -= 2 * size
            size *= LOSS
        }
        return 0f
    }

    companion object {
        val BOUNCES = 1..8
        /** What is left of how long a bounce takes in the next one. */
        private const val LOSS = 0.65f

        /** For a layer that starts from [x] and [y]: to the other side of the sticker. */
        fun from(x: Float, y: Float, way: Way) = Travel(if (x <= 0.5f) 0.85f else 0.15f, y, way)
    }
}
