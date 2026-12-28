package com.iannox.kibo.stickers.design

import com.iannox.kibo.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * How a text of [width] and [height], that would be straight, follows a [curve]: up for [bendPct] over 0, else down. On a
 * sticker with [room] from its middle to its edges.
 */
internal class TextBend(private val curve: Curve, bendPct: Int, private val width: Float, private val height: Float, textSize: Float, room: Float) {
    enum class Curve(val label: Int) {
        NONE(R.string.curve_none),
        ARC(R.string.curve_arc),
        /** Along the edges of the sticker, whatever is written. */
        RING(R.string.curve_ring),
        WAVE(R.string.curve_wave)
    }

    /** Where a point goes, and how much what is there turns, in radians. */
    data class Place(val x: Float, val y: Float, val angle: Float)

    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
        val centerX get() = (left + right) / 2
        val centerY get() = (top + bottom) / 2
    }

    private val bend = bendPct / 100f

    /** Of the circle it goes along, less than 0 for one over it; 0 for a straight one. */
    private val radius = when {
        curve == Curve.RING -> (room - height / 2) * bend
        curve != Curve.ARC || bendPct == 0 -> 0f
        // At its most it goes all around, with some room between its ends. Closer, more lines would cross in the middle.
        else -> maxOf((width + textSize / 2) / (2 * PI.toFloat() * abs(bend)), height * 0.75f) * (if (bend < 0) -1 else 1)
    }

    /** Whether it does not go over itself. */
    val hasRoom = curve != Curve.RING || abs(radius) >= height * 0.75f && width + textSize / 2 <= 2 * PI.toFloat() * (abs(radius) - height / 2)

    /** For what is at [x] and [y] from the middle of the straight text. */
    fun at(x: Float, y: Float): Place = when {
        curve == Curve.WAVE -> {
            val turn = 2 * PI.toFloat() / width
            val tall = width * 0.15f * bend
            val angle = atan(-tall * turn * cos(turn * x))
            Place(x - sin(angle) * y, -tall * sin(turn * x) + cos(angle) * y, angle)
        }
        radius == 0f -> Place(x, y, 0f)
        else -> {
            val angle = x / radius
            // The middle of a ring is that of the sticker, the middle of an arc is that of the text.
            Place(sin(angle) * (radius - y), (if (curve == Curve.RING) 0f else radius) - cos(angle) * (radius - y), angle)
        }
    }

    /** What the letters take up. */
    val lettersBox: Box by lazy {
        val edge = (0..STEPS).flatMap { i -> listOf(-height / 2, height / 2).map { at(width * (i / STEPS.toFloat() - 0.5f), it) } }
        Box(edge.minOf { it.x }, edge.minOf { it.y }, edge.maxOf { it.x }, edge.maxOf { it.y })
    }

    /** What holds all of it: of a ring, the whole of that. */
    val box: Box = if (curve == Curve.RING) {
        val reach = abs(radius) + height / 2
        Box(-reach, -reach, reach, reach)
    } else {
        lettersBox
    }

    /** Whether a point, from the middle of [box], is on it or [slack] off. */
    fun has(x: Float, y: Float, slack: Float) = curve != Curve.RING || abs(hypot(x, y) - abs(radius)) <= height / 2 + slack

    /** The line its middle goes along. */
    fun line(): List<Place> = List(STEPS + 1) { at(width * (it / STEPS.toFloat() - 0.5f), 0f) }

    companion object {
        /** How small a ring can be. */
        const val MIN_RING_PCT = 30
        private const val STEPS = 48
    }
}
