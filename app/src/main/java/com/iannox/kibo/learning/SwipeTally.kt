package com.iannox.kibo.learning

/** How many swipes are recorded of each word, and those Kibo misreads: null until they were all replayed. */
internal data class SwipeTally(val counts: List<LearnedVocabulary.Entry>, val misreads: Map<String, GlideTuner.Misread>? = null) {
    val misreadWords get() = misreads?.count { it.value.wrong > 0 } ?: 0

    fun without(word: String) = SwipeTally(counts.filterNot { it.word == word }, misreads?.minus(word))

    /** With one more swipe of [word] ([delta] 1), or one less (-1). [read] is how Kibo reads it, null if it can not. */
    fun counting(word: String, read: Pair<Boolean, String>?, delta: Int) =
        SwipeTally(countsWith(word, delta), if (read == null) misreads else misreads?.let { it + (word to misreadWith(it[word], read, delta)) })

    private fun countsWith(word: String, delta: Int): List<LearnedVocabulary.Entry> {
        if (counts.none { it.word == word }) return if (delta > 0) counts + LearnedVocabulary.Entry(word, delta) else counts
        return counts.mapNotNull { e ->
            if (e.word != word) e else LearnedVocabulary.Entry(e.word, e.uses + delta).takeIf { it.uses > 0 }
        }
    }

    private fun misreadWith(before: GlideTuner.Misread?, read: Pair<Boolean, String>, delta: Int): GlideTuner.Misread {
        val m = before ?: GlideTuner.Misread(0, 0, "", 0)
        val (isRight, readAs) = read
        val wrong = m.wrong + if (isRight) 0 else delta
        val topAsCount = m.topAsCount + if (!isRight && readAs == m.topAs) delta else 0
        return GlideTuner.Misread(wrong, (m.checked + delta).coerceAtLeast(0), m.topAs, topAsCount)
    }
}
