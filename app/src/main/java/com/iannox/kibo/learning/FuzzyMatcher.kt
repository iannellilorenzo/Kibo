package com.iannox.kibo.learning

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Ranks words against a search query, tolerant of case, accents, punctuation and small typos.
 * Works on Unicode code points, so it behaves the same for Latin, Greek, Cyrillic, Hebrew,
 * Arabic or CJK text.
 */
object FuzzyMatcher {

    /** A query or candidate reduced once to the code points that matching compares. */
    class Key(val text: String) {
        internal val cps: IntArray = fold(text)
    }

    /** Higher is better; null when [candidate] is too far from [query]. An empty query matches all. */
    fun score(query: Key, candidate: Key): Int? {
        val q = query.cps
        val c = candidate.cps
        if (q.isEmpty()) return 0
        if (c.isEmpty()) return null
        val extra = minOf(abs(c.size - q.size), 49)
        val at = indexOf(c, q)
        // Score bands never overlap: exact > prefix > substring > typo > scattered letters.
        when {
            at == 0 && c.size == q.size -> return 1000
            at == 0 -> return 900 - extra
            at > 0 -> return 800 - minOf(at * 4 + extra, 99)
        }
        val maxEdits = when {
            q.size <= 2 -> 0
            q.size <= 5 -> 1
            else -> 2
        }
        val edits = prefixEditDistance(q, c, maxEdits)
        if (edits <= maxEdits) return 650 - 100 * edits - extra
        if (q.size >= 3) {
            val gaps = subsequenceGaps(q, c)
            if (gaps >= 0) return 300 - minOf(gaps, 99)
        }
        return null
    }

    /** Items matching [query], best first; ties keep their original order. */
    fun <T> rank(query: String, items: List<T>, keyOf: (T) -> Key): List<T> {
        val q = Key(query)
        return items.mapNotNull { item -> score(q, keyOf(item))?.let { item to it } }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    /**
     * Case-folds, then decomposes (NFKD) so accents become separate marks that are dropped:
     * "Perché" and "perche", "Ёлка" and "елка", "ﬁ" and "fi" compare equal. Marks outside the
     * diacritic blocks (Indic vowel signs, for instance) are kept because they change the letter.
     */
    internal fun fold(text: String): IntArray {
        val decomposed = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        // Each char yields at most two code points (see LIGATURES).
        val out = IntArray(decomposed.length * 2)
        var n = 0
        var i = 0
        while (i < decomposed.length) {
            val cp = decomposed.codePointAt(i)
            i += Character.charCount(cp)
            if (isDiacritic(cp)) continue
            val expansion = LIGATURES[cp]
            if (expansion != null) {
                for (ch in expansion) out[n++] = ch.code
                continue
            }
            val type = Character.getType(cp)
            val kept = Character.isLetterOrDigit(cp) ||
                type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt()
            if (kept) out[n++] = cp
        }
        return out.copyOf(n)
    }

    // Letters NFKD leaves whole although people type them as plain ASCII.
    private val LIGATURES: Map<Int, String> = mapOf(
        'ß'.code to "ss", 'æ'.code to "ae", 'œ'.code to "oe", 'ø'.code to "o", 'đ'.code to "d",
        'ł'.code to "l", 'ı'.code to "i", 'þ'.code to "th", 'ð'.code to "d", 'ħ'.code to "h",
    )

    private fun isDiacritic(cp: Int): Boolean =
        cp in 0x0300..0x036F || cp in 0x1AB0..0x1AFF || cp in 0x1DC0..0x1DFF ||
            cp in 0x20D0..0x20FF || cp in 0xFE20..0xFE2F ||
            cp in 0x0591..0x05C7 || // Hebrew points
            cp in 0x064B..0x065F || cp == 0x0670 // Arabic harakat

    private fun indexOf(c: IntArray, q: IntArray): Int {
        outer@ for (start in 0..c.size - q.size) {
            for (k in q.indices) {
                if (c[start + k] != q[k]) continue@outer
            }
            return start
        }
        return -1
    }

    /**
     * Fewest insertions, deletions, substitutions or adjacent swaps turning [q] into some prefix
     * of [c] (so "perhce" finds "perchè" and "acqa" finds "acquario"). Returns [maxEdits] + 1 as
     * soon as no prefix can stay within budget.
     */
    private fun prefixEditDistance(q: IntArray, c: IntArray, maxEdits: Int): Int {
        val width = c.size + 1
        var twoBack = IntArray(width)
        var prev = IntArray(width) { it }
        var cur = IntArray(width)
        for (i in 1..q.size) {
            cur[0] = i
            var rowMin = i
            for (j in 1..c.size) {
                val sub = if (q[i - 1] == c[j - 1]) 0 else 1
                var d = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + sub)
                if (i > 1 && j > 1 && q[i - 1] == c[j - 2] && q[i - 2] == c[j - 1]) {
                    d = minOf(d, twoBack[j - 2] + 1)
                }
                cur[j] = d
                rowMin = minOf(rowMin, d)
            }
            if (rowMin > maxEdits) return maxEdits + 1
            val recycled = twoBack
            twoBack = prev
            prev = cur
            cur = recycled
        }
        return prev.min()
    }

    /** Letters skipped in [c] to find [q] in order ("prch" in "perché"), or -1 if absent. */
    private fun subsequenceGaps(q: IntArray, c: IntArray): Int {
        var k = 0
        var gaps = 0
        for (cp in c) {
            if (k < q.size && cp == q[k]) k++ else if (k in 1 until q.size) gaps++
        }
        return if (k == q.size) gaps else -1
    }
}
