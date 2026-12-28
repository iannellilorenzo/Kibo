package com.iannox.kibo.settings

import com.iannox.kibo.KrustBridge.GlideFit

/** What came of tuning the swipes to the user's own. */
internal enum class TuningResult {
    /** No better one was found than the tuning in use. */
    KEPT_TUNING,
    KEPT_DEFAULT,
    /** The tuning in use did worse than none. */
    BACK_TO_DEFAULT,
    IMPROVED;

    companion object {
        fun of(fit: GlideFit) = when {
            !fit.changed && fit.spec.isNotEmpty() -> KEPT_TUNING
            !fit.changed -> KEPT_DEFAULT
            fit.spec.isEmpty() -> BACK_TO_DEFAULT
            else -> IMPROVED
        }
    }
}

/** How long ago something was, in the largest [unit] there is one of. */
internal data class Ago(val count: Long, val unit: Unit) {
    enum class Unit { MINUTES, HOURS, DAYS }

    companion object {
        /** What is not a minute old yet is one. */
        fun of(ms: Long): Ago {
            val minutes = (ms / 60_000).coerceAtLeast(1)
            return when {
                minutes < 60 -> Ago(minutes, Unit.MINUTES)
                minutes < 24 * 60 -> Ago(minutes / 60, Unit.HOURS)
                else -> Ago(minutes / (24 * 60), Unit.DAYS)
            }
        }
    }
}
