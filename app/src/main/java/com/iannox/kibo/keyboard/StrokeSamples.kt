package com.iannox.kibo.keyboard

/**
 * The points of a glide as its decoder wants them: one for each stretch of time, so that many of them
 * in one place are a finger that stopped there. Android sends none while a finger is perfectly still:
 * the point it rests on is repeated for as long as it did, or the clearest stops would not show.
 * Not the first: the glide only starts once the finger is well on its way from there.
 */
internal class StrokeSamples {
    private val xBuffer = SampleBuffer(128)
    private val yBuffer = SampleBuffer(128)
    private var lastMs = 0L

    val size get() = xBuffer.size
    val xs get() = xBuffer.toFloatArray()
    val ys get() = yBuffer.toFloatArray()

    fun add(x: Float, y: Float, timeMs: Long) {
        val gapMs = timeMs - lastMs
        lastMs = timeMs
        if (size > 1 && gapMs >= STILL_MS) {
            val restX = xBuffer[size - 1]
            val restY = yBuffer[size - 1]
            repeat((gapMs / SAMPLE_MS).coerceAtMost(MAX_REPEATS).toInt()) { put(restX, restY) }
        }
        put(x, y)
    }

    fun clear() {
        xBuffer.clear()
        yBuffer.clear()
    }

    private fun put(x: Float, y: Float) {
        xBuffer.add(x)
        yBuffer.add(y)
    }

    private companion object {
        /** Longer than the pause between two samples of a moving finger on any screen. */
        const val STILL_MS = 40L

        /** The pause between two samples of most screens. */
        const val SAMPLE_MS = 8L

        /** Half a second: the decoder tells no longer stop from it. */
        const val MAX_REPEATS = 60L
    }
}
