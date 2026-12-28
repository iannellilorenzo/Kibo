package com.iannox.kibo.learning

import com.iannox.kibo.prefs.mergeOlder

/**
 * What Kibo may write by itself, learned from what the user undid. A word undone more often than
 * kept is still suggested, but no longer written unasked, until it is picked from the bar.
 */
internal class WritingTrust(saved: Map<String, Int> = emptyMap()) {
    private val doubts = LinkedHashMap(saved)

    /** Doubt per word, least recently undone first; words never undone have none. */
    val entries: Map<String, Int> get() = doubts

    fun mayWrite(word: String): Boolean = (doubts[word] ?: 0) < MAX_DOUBT

    /** The words not to write, least recently undone first. */
    val held: List<String> get() = doubts.keys.filterNot(::mayWrite)

    /** Kibo wrote [word], or the user picked it. True when [entries] changed. */
    fun onWritten(word: String): Boolean {
        val doubt = doubts[word] ?: return false
        if (doubt > 1) doubts[word] = doubt - 1 else doubts.remove(word)
        return true
    }

    /** True when this is what stops Kibo from writing [word]. */
    fun onUndone(word: String): Boolean {
        val couldWrite = mayWrite(word)
        val doubt = (doubts.remove(word) ?: 0) + UNDONE_DOUBT
        doubts[word] = doubt.coerceAtMost(MAX_DOUBT)
        if (doubts.size > MAX_WORDS) doubts.remove(doubts.keys.first())
        return couldWrite && !mayWrite(word)
    }

    /** Adds the doubts another phone gathered, as older than the ones here. */
    fun merge(other: Map<String, Int>) {
        val merged = mergeOlder(doubts, other, MAX_WORDS) { here, there -> maxOf(here, there) }
        doubts.clear()
        for ((word, doubt) in merged) doubts[word] = doubt.coerceIn(1, MAX_DOUBT)
    }

    fun forget(matches: (String) -> Boolean) {
        doubts.keys.removeAll(matches)
    }

    private companion object {
        // Being written takes one doubt away, so undoing it adds one on balance.
        const val UNDONE_DOUBT = 2
        // Reached by undoing the same word twice in a row: once may be a slip.
        const val MAX_DOUBT = 3
        const val MAX_WORDS = 200
    }
}
