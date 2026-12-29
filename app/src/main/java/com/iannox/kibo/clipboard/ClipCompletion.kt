package com.iannox.kibo.clipboard

/** The [text] of a pinned clip, whose first [typed] characters, or those of its name, are what is before the cursor, whatever their case. */
data class ClipCompletion(val text: String, val typed: Int, private val name: String? = null) {
    /** Whether [before] still ends in what it was offered for. */
    fun follows(before: String?): Boolean = (name ?: text).take(typed).equals(before, ignoreCase = true)

    companion object {
        private const val MAX_OFFERED = 2
        private const val SHORTEST_NAME = 2

        /** Those of [clips] that [before] starts with at least [least] characters, spaces aside, or that it calls by name if [byName]; the ones it says more of first. */
        internal fun of(before: String, clips: List<ClipboardHistory.Entry>, least: Int, byName: Boolean = true): List<ClipCompletion> =
            clips.mapNotNull { clip ->
                val text = clip.text.trim()
                typedOf(before, text, least, whole = false)?.let { ClipCompletion(text, it) }
                    ?: clip.name?.takeIf { byName }?.let { name ->
                        // A short one is called by all of it.
                        typedOf(before, name, least.coerceAtMost(name.length).coerceAtLeast(SHORTEST_NAME), whole = true)?.let { ClipCompletion(text, it, name) }
                    }
            }.distinctBy { it.text }.sortedByDescending { it.typed }.take(MAX_OFFERED)

        /** Null if there is too little of [clip], or all of it where the [whole] of it gives nothing more. */
        private fun typedOf(before: String, clip: String, least: Int, whole: Boolean): Int? {
            for (length in minOf(before.length, clip.length) downTo least) {
                val start = before.length - length
                if (!before.regionMatches(start, clip, 0, length, ignoreCase = true)) continue
                if (start > 0 && before[start - 1].isLetterOrDigit() && clip[0].isLetterOrDigit()) continue
                if (length == clip.length && !whole) return null
                return length.takeIf { clip.take(length).count { !it.isWhitespace() } >= least }
            }
            return null
        }
    }
}
