package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.LearningEngine
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.mergeOlder
import com.iannox.kibo.prefs.parseCounts
import com.iannox.kibo.prefs.serializeCounts
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages

/** A word the user writes: how strongly it is learned and in which languages it was written. */
data class LearnedWord(val freq: Int, val languages: Set<String>) {
    /**
     * A word typed and left as it is only reaches the engine the second time, as on Gboard:
     * a typo that slipped past autocorrect once must not become a word autocorrect keeps.
     * Picking a word on purpose (from the bar, or by undoing a correction) is enough at once.
     */
    val confirmed get() = freq >= CONFIRMED_FREQ

    internal companion object {
        const val NEW_FREQ = 400
        const val CONFIRMED_FREQ = 550
        const val MAX_FREQ = 25_000
    }
}

/**
 * Where [LearnedVocabulary] is stored: the words, the pairs they were written in, and those the user
 * removed or kept. It all locks on [KiboPrefs], as the load that hands it to the engine does; so do
 * the calls that ask the engine how to learn a word, whose answer depends on the dictionaries in use.
 */
object LearnedWords {
    internal const val KEY_WORDS = "learned_words_v1"
    internal const val KEY_HISTORY = "word_history_v1"
    internal const val KEY_BLOCKED = "blocked_words"
    internal const val KEY_KEPT = "kept_words"

    private const val MAX_WORDS = 300
    // Keeps the persisted string around 60 KB; the least recently used pairs go first.
    private const val MAX_HISTORY_PAIRS = 3000

    /** Letters with apostrophes only inside them ("l'ho"): what is worth learning as a word. */
    fun isWordSpelling(word: String): Boolean =
        word.isNotEmpty() && word.first().isLetter() && word.last().isLetter() &&
            word.all { it.isLetter() || it == '\'' }

    /** Least recently reinforced first. */
    fun words(context: Context): Map<String, LearnedWord> =
        parseWords(KiboPrefs.prefs(context).getString(KEY_WORDS, null).orEmpty())

    private fun parseWords(raw: String): Map<String, LearnedWord> {
        val result = LinkedHashMap<String, LearnedWord>()
        for (entry in raw.split(ENTRY_SEP)) {
            val parts = entry.split(SEP)
            val freq = parts.getOrNull(1)?.toIntOrNull() ?: continue
            // Words learned before their language was recorded count in every language.
            if (parts[0].isNotEmpty()) result[parts[0]] = LearnedWord(freq, Languages.parseSet(parts.getOrNull(2)))
        }
        return result
    }

    private fun serializeWords(words: Map<String, LearnedWord>): String =
        words.entries.joinToString(ENTRY_SEP) { (word, learned) ->
            "$word$SEP${learned.freq}$SEP${learned.languages.joinToString(",")}"
        }

    private fun saveWords(context: Context, words: Map<String, LearnedWord>) =
        KiboPrefs.prefs(context).edit().putString(KEY_WORDS, serializeWords(words)).apply()

    /** Learns [rawWord] in the languages being written, where alone it will be suggested and glided. */
    fun record(context: Context, rawWord: String, boost: Int, engine: LearningEngine = KrustBridge) {
        synchronized(KiboPrefs) {
            val clean = engine.safeLearnableWord(rawWord.trim().lowercase())
            if (clean.length < 2 || !isWordSpelling(clean)) return

            val current = LinkedHashMap(words(context))
            val previous = current.remove(clean)
            val learned = LearnedWord(
                freq = ((previous?.freq ?: LearnedWord.NEW_FREQ) + boost).coerceAtMost(LearnedWord.MAX_FREQ),
                languages = previous?.languages.orEmpty() + LanguageSettings.getWritingLanguages(context)
            )
            current[clean] = learned

            // The most recently reinforced ones stay.
            saveWords(context, current.entries.toList().takeLast(MAX_WORDS).associate { it.key to it.value })

            if (!learned.confirmed) return
            // The engine gets the whole frequency once, as a reload would, then each boost.
            engine.safeLearnWord(clean, if (previous?.confirmed == true) boost else learned.freq)
        }
    }

    /** Takes back the [boost] of [record], for a word the keyboard wrote and the user undid. */
    fun unlearn(context: Context, rawWord: String, boost: Int, engine: LearningEngine = KrustBridge) {
        synchronized(KiboPrefs) {
            val word = engine.safeLearnableWord(rawWord.trim().lowercase())
            val current = LinkedHashMap(words(context))
            val previous = current[word] ?: return
            val left = previous.copy(freq = previous.freq - boost)
            if (left.freq > LearnedWord.NEW_FREQ) current[word] = left else current.remove(word)
            saveWords(context, current)
            // Unconfirmed words never reach the engine, so one that is so again leaves it altogether.
            if (previous.confirmed) engine.safeUnlearnWord(word, if (left.confirmed) boost else previous.freq)
        }
    }

    /** What [mergeWords] would take of what another phone [saved]. */
    fun wordsIn(saved: String): Map<String, LearnedWord> = parseWords(saved).filterKeys(::isWordSpelling)

    /** What a phone [saved], by preference, with nothing in it of the [words]. */
    fun without(saved: Map<String, String>, words: Set<String>): Map<String, String> = saved.mapValues { (key, value) ->
        when (key) {
            KEY_WORDS -> serializeWords(parseWords(value) - words)
            KEY_HISTORY -> serializeCounts(parseCounts(value).filterKeys { parsePair(it).run { word !in words && prev !in words } })
            KEY_BLOCKED, KEY_KEPT -> (parseLines(value) - words).joinToString("\n")
            // The doubts, about a word or two of them after their language.
            else -> serializeCounts(parseCounts(value).filterKeys { key -> key.split(SEP).none { it in words } })
        }
    }

    /** Adds the words another phone [saved]. Returns how many of them are known now. */
    fun mergeWords(context: Context, saved: String): Int {
        val incoming = wordsIn(saved).mapValues { it.value.copy(freq = it.value.freq.coerceIn(LearnedWord.NEW_FREQ, LearnedWord.MAX_FREQ)) }
        synchronized(KiboPrefs) {
            val merged = mergeOlder(words(context), incoming, MAX_WORDS) { here, there ->
                LearnedWord(maxOf(here.freq, there.freq), here.languages + there.languages)
            }
            saveWords(context, merged)
            return incoming.keys.count { it in merged }
        }
    }

    // Parsed once per process, so recording a word does not re-parse the whole history.
    private var historyCache: LinkedHashMap<String, Int>? = null

    /**
     * Keys are `language + SEP + prev + SEP + word`, ordered from least to most recently used.
     * Pairs recorded before languages were tracked have no language part and count in every language.
     */
    private fun history(context: Context): LinkedHashMap<String, Int> {
        historyCache?.let { return it }
        return parseCounts(KiboPrefs.prefs(context).getString(KEY_HISTORY, null)).also { historyCache = it }
    }

    private fun saveHistory(context: Context, history: Map<String, Int>) =
        KiboPrefs.prefs(context).edit().putString(KEY_HISTORY, serializeCounts(history)).apply()

    private class HistoryPair(val language: String?, val prev: String, val word: String)

    private fun parsePair(key: String): HistoryPair {
        val parts = key.split(SEP)
        return if (parts.size >= 3) {
            HistoryPair(parts[0], parts[1], parts[2])
        } else {
            HistoryPair(null, parts[0], parts.getOrElse(1) { "" })
        }
    }

    /** `prev\tword\tcount\tlanguage mask` lines for [KrustBridge.safeLoadWordHistory]. */
    fun historyTsv(context: Context): String = synchronized(KiboPrefs) {
        buildString {
            for ((key, count) in history(context)) {
                val pair = parsePair(key)
                val mask = pair.language?.let { Languages.mask(it) } ?: KrustBridge.LANG_MASK_ALL
                append(pair.prev).append('\t').append(pair.word).append('\t')
                    .append(count).append('\t').append(mask).append('\n')
            }
        }
    }

    /**
     * Counts [word] as committed right after [prevWord] ("" at the start of a sentence).
     * A negative [delta] retracts a word the user rejected just after the keyboard wrote it.
     */
    fun recordPair(
        context: Context,
        prevWord: String,
        word: String,
        delta: Int,
        engine: LearningEngine = KrustBridge
    ) {
        synchronized(KiboPrefs) {
            val w = engine.safeLearnableWord(word.trim().lowercase())
            if (w.length < 2 || !isWordSpelling(w)) return
            // Kept as written: glide decoding looks the pair up by the raw word before the cursor.
            val p = prevWord.trim().lowercase()
            val map = history(context)
            val languageKey = LanguageSettings.getActiveLanguage(context) + SEP + p + SEP + w
            val legacyKey = p + SEP + w
            // A rejection must also retract a pair counted before languages were recorded, or it
            // comes back on the next history load.
            val key = if (delta < 0 && languageKey !in map && legacyKey in map) legacyKey else languageKey
            val count = (map.remove(key) ?: 0) + delta
            if (count > 0) map[key] = count
            while (map.size > MAX_HISTORY_PAIRS) {
                map.remove(map.keys.first())
            }
            saveHistory(context, map)
            engine.safeRecordWordHistory(p, w, delta)
        }
    }

    /** Adds the word pairs another phone [saved]. The engine takes them in on its next reload. */
    fun mergeHistory(context: Context, saved: String) {
        val incoming = parseCounts(saved).filterValues { it > 0 }
        synchronized(KiboPrefs) {
            val history = history(context)
            val merged = mergeOlder(history, incoming, MAX_HISTORY_PAIRS) { here, there -> maxOf(here, there) }
            history.clear()
            history.putAll(merged)
            saveHistory(context, history)
        }
    }

    /** How many times each word was committed, summed over the words that preceded it. */
    fun uses(context: Context): Map<String, Int> = synchronized(KiboPrefs) {
        val uses = HashMap<String, Int>()
        for ((key, count) in history(context)) {
            val word = key.substringAfterLast(SEP)
            uses[word] = (uses[word] ?: 0) + count
        }
        uses
    }

    /**
     * Forgets [words] as learned words and from every history pair, as previous word too.
     * The engine keeps them until the next [KiboDictionaryLoader.reloadAllAsync].
     */
    fun forget(context: Context, words: Collection<String>) {
        val doomed = words.mapTo(HashSet()) { it.trim().lowercase() }
        synchronized(KiboPrefs) {
            val learned = words(context) - doomed
            val history = history(context)
            history.keys.removeAll { key -> parsePair(key).let { it.prev in doomed || it.word in doomed } }
            KiboPrefs.prefs(context).edit()
                .putString(KEY_WORDS, serializeWords(learned))
                .putString(KEY_HISTORY, serializeCounts(history))
                .apply()
        }
    }

    fun clear(context: Context) {
        synchronized(KiboPrefs) {
            history(context).clear()
            KiboPrefs.prefs(context).edit().remove(KEY_WORDS).remove(KEY_HISTORY).apply()
        }
    }

    /** Lowercase words removed from suggestions, oldest first. */
    fun blocked(context: Context): Set<String> = parseLines(KiboPrefs.prefs(context).getString(KEY_BLOCKED, null))

    fun setBlocked(context: Context, words: Collection<String>, engine: LearningEngine = KrustBridge) {
        synchronized(KiboPrefs) {
            KiboPrefs.prefs(context).edit().putString(KEY_BLOCKED, words.joinToString("\n")).apply()
            engine.safeSetBlockedWords(words)
        }
    }

    /** Learned words the user said are spelled as meant, though one slip from a dictionary word. */
    fun kept(context: Context): Set<String> = parseLines(KiboPrefs.prefs(context).getString(KEY_KEPT, null))

    fun keep(context: Context, words: Collection<String>) {
        synchronized(KiboPrefs) {
            val kept = kept(context) + words.map { it.trim().lowercase() }
            KiboPrefs.prefs(context).edit().putString(KEY_KEPT, kept.joinToString("\n")).apply()
        }
    }

    internal fun parseLines(stored: String?): Set<String> =
        stored?.split('\n')?.filterTo(LinkedHashSet()) { it.isNotEmpty() } ?: emptySet()
}
