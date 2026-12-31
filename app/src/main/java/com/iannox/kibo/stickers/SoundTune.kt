package com.iannox.kibo.stickers

/** How loud a sound is, and how slowly it comes and goes. */
internal data class SoundTune(val volumePct: Int = USUAL_PCT, val fadeInMs: Int = 0, val fadeOutMs: Int = 0) {
    /** How much louder it is made [ms] after it starts, with [leftMs] to its end. */
    fun gainAt(ms: Float, leftMs: Float): Float = volumePct / 100f * reached(ms, fadeInMs) * reached(leftMs, fadeOutMs)

    private fun reached(ms: Float, fadeMs: Int) = if (fadeMs == 0) 1f else (ms / fadeMs).coerceIn(0f, 1f)

    /** For [read]: nothing for a sound as it is. */
    fun write() = listOfNotNull(
        "$VOLUME$volumePct".takeIf { volumePct != USUAL_PCT }, "$IN$fadeInMs".takeIf { fadeInMs != 0 }, "$OUT$fadeOutMs".takeIf { fadeOutMs != 0 }
    ).joinToString(" ")

    companion object {
        const val USUAL_PCT = 100

        /** Those to pick from: the last ones are for who wants a sound to distort. */
        val LEVELS_PCT = (10..200 step 10) + listOf(250, 300, 400, 500, 600, 700, 800, 900, 1000)
        const val MAX_FADE_MS = 3_000
        private const val VOLUME = "volume="
        private const val IN = "in="
        private const val OUT = "out="

        fun read(written: String) = SoundTune(
            (numberIn(written, VOLUME) ?: USUAL_PCT).coerceIn(LEVELS_PCT.first(), LEVELS_PCT.last()),
            (numberIn(written, IN) ?: 0).coerceIn(0, MAX_FADE_MS), (numberIn(written, OUT) ?: 0).coerceIn(0, MAX_FADE_MS)
        )

        /** What comes after [key] among the words [written]. */
        fun numberIn(written: String, key: String): Int? = written.split(' ').find { it.startsWith(key) }?.removePrefix(key)?.toIntOrNull()
    }
}
