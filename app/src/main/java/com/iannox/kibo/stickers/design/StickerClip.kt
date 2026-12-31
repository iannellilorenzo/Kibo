package com.iannox.kibo.stickers.design

import com.iannox.kibo.stickers.SoundTune

/** Which part of something that moves a sticker is made of, and how it goes. */
internal data class StickerClip(
    val fromMs: Int = 0,
    val lengthMs: Int = DEFAULT_MS,
    val withSound: Boolean = true,
    val speedPct: Int = 100,
    val order: Order = Order.FORWARD,
    val stepMs: Int = STEP_MS,
    /** Of the sound it has by itself. */
    val tune: SoundTune = SoundTune()
) {
    enum class Order { FORWARD, BACKWARD, BOTH_WAYS }

    /** The most of the source it can take, not to be longer than [MAX_MS] itself. */
    val longestMs get() = sourceLasting(MAX_MS)

    /** How much of the source makes [ms] of the sticker. */
    fun sourceLasting(ms: Int) = ms * speedPct / 100 / (if (order == Order.BOTH_WAYS) 2 else 1)

    /** Not longer than it can be, once something else about it changed. */
    fun fitted() = if (lengthMs == ALL_MS) this else copy(lengthMs = minOf(lengthMs, longestMs))

    /** How many moments to take of a source that lasts [durationMs], before [inOrder]. */
    fun count(durationMs: Long): Int {
        val takenMs = minOf(lengthMs.toLong(), longestMs.toLong(), durationMs - fromMs)
        return (takenMs * 100 / speedPct / stepMs).toInt().coerceAtLeast(1)
    }

    /** The moment of the source that is the [n]th. */
    fun sourceMs(n: Int) = fromMs + (n.toLong() * stepMs * speedPct / 100).toInt()

    /** How many moments the sticker has, made of [count] of the source. */
    fun steps(count: Int) = if (order == Order.BOTH_WAYS) count + maxOf(0, count - 2) else count

    /** How long the sticker goes on for, made of [count] moments of the source. */
    fun lastsMs(count: Int) = steps(count) * stepMs

    /** What of the source [count] moments take. */
    fun sourceLengthMs(count: Int) = sourceMs(count) - fromMs

    /** The moments of what lasts [durationMs], one for each step of the sticker. */
    fun moments(durationMs: Int): List<Int> = inOrder(List(count(durationMs.toLong()), ::sourceMs))

    /** On the way back, the [returning] ones take their place. */
    fun <T> inOrder(moments: List<T>, returning: List<T> = moments): List<T> = when (order) {
        Order.FORWARD -> moments
        Order.BACKWARD -> moments.asReversed()
        // The ones at the ends are not shown twice in a row.
        Order.BOTH_WAYS -> moments + returning.subList(minOf(1, returning.lastIndex), returning.lastIndex).asReversed()
    }

    /** Whether it leaves what lasts [durationMs] as it is. */
    fun keepsAll(durationMs: Int) = fromMs == 0 && lengthMs >= durationMs && speedPct == 100 && order == Order.FORWARD

    companion object {
        /** Twelve and a half a second: times in a GIF go by hundredths. */
        const val STEP_MS = 80
        const val DEFAULT_MS = 5_000
        const val MAX_MS = 10_000
        const val MIN_MS = 500
        const val ALL_MS = Int.MAX_VALUE

        /**
         * How something goes at the [pace] of something else, if it has one. [own] is how it goes by itself: null for
         * what does not move, which then does only for what is over it.
         */
        fun paced(own: StickerClip?, pace: StickerClip?): StickerClip? = when {
            pace == null -> own
            own == null -> StickerClip(lengthMs = pace.lengthMs.coerceIn(MIN_MS, MAX_MS), stepMs = pace.stepMs)
            else -> own.copy(speedPct = pace.speedPct, order = pace.order, stepMs = pace.stepMs).fitted()
        }
    }
}
