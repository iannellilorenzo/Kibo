package com.iannox.kibo.clipboard

/** The [text] of a pinned clip whose first [typed] characters are what is before the cursor, whatever their case. */
data class ClipCompletion(val text: String, val typed: Int) {
    companion object {
        private const val MAX_OFFERED = 2

        /** Those of [clips] that [before] starts with at least [least] characters, spaces aside; the ones it says more of first. */
        fun of(before: String, clips: List<String>, least: Int): List<ClipCompletion> = clips.map(String::trim).distinct()
            .mapNotNull { clip -> typedOf(before, clip, least)?.let { ClipCompletion(clip, it) } }
            .sortedByDescending { it.typed }.take(MAX_OFFERED)

        private fun typedOf(before: String, clip: String, least: Int): Int? {
            for (length in minOf(before.length, clip.length) downTo least) {
                val start = before.length - length
                if (!before.regionMatches(start, clip, 0, length, ignoreCase = true)) continue
                if (start > 0 && before[start - 1].isLetterOrDigit() && clip[0].isLetterOrDigit()) continue
                // All there already.
                if (length == clip.length) return null
                return length.takeIf { clip.take(length).count { !it.isWhitespace() } >= least }
            }
            return null
        }
    }
}
