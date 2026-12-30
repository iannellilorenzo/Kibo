package com.iannox.kibo.words

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.ui.SearchQuery

/** The words, or short phrases, the user gave to some things, for each to be offered as they are written. */
internal open class WordLists(val key: String) {
    private class Words(val written: List<String>) {
        /** As they are compared. */
        val folded = written.map(SearchQuery::fold)
    }

    /** What is stored and what it says: asked at every key, it is read again only once changed. */
    @Volatile
    private var read = "" to emptyMap<String, Words>()

    fun of(context: Context, thing: String): List<String> = all(context)[thing]?.written.orEmpty()

    /** Those in a list the user wrote. */
    fun parse(list: String): List<String> = list.split(',', ';', '\n')
        .map { cleanEntryField(it.replace(SPACES, " ")).take(MAX_LENGTH).trim() }
        // An accent by itself folds to nothing, which every text ends with.
        .filter { SearchQuery.fold(it).isNotEmpty() }
        .distinctBy(SearchQuery::fold)
        .take(MAX_WORDS)

    /** Those all of [things] have. */
    fun shared(context: Context, things: Collection<String>): List<String> =
        things.map { of(context, it) }.reduceOrNull { shared, words -> shared.filter(words::contains) }.orEmpty()

    /** Puts [words] in the place of the ones [things] [shared]: those only some of them have stay. */
    fun replaceShared(context: Context, things: Collection<String>, words: List<String>) {
        val before = shared(context, things)
        set(context, things.associateWith { of(context, it) - before.toSet() + words })
    }

    @Synchronized
    fun set(context: Context, words: Map<String, List<String>>) =
        store(context, written(context) + words.mapValues { (_, some) -> some.distinctBy(SearchQuery::fold) })

    @Synchronized
    fun forget(context: Context, things: Collection<String>) =
        store(context, written(context) - things.toSet())

    /** The things whose words end the text [before] the cursor, maybe with a space after them. */
    fun calledBy(context: Context, before: String): List<String> {
        val all = all(context)
        if (all.isEmpty()) return emptyList()
        val end = endOf(before)
        return all.filterValues { words -> words.folded.any { end.endsWithWord(it) } }.keys.toList()
    }

    /** Of the words that end the text [before] the cursor, as in [calledBy], the longest, folded. */
    fun callingWord(context: Context, before: String): String? {
        val end = endOf(before)
        return all(context).values.flatMap { it.folded }.filter { end.endsWithWord(it) }.maxByOrNull { it.length }
    }

    /** The things with a word, or a part of a phrase, that starts with [start]. */
    fun startingWith(context: Context, start: String): List<String> {
        val folded = SearchQuery.fold(start)
        return all(context).filterValues { words -> words.folded.any { it.startsWith(folded) || " $folded" in it } }.keys.toList()
    }

    /** The end of [before], folded: one character more than any word, to tell where it starts. */
    private fun endOf(before: String) = SearchQuery.fold(before.removeSuffix(" ").takeLast(MAX_LENGTH + 1))

    private fun String.endsWithWord(word: String) = endsWith(word) && getOrNull(lastIndex - word.length)?.isLetterOrDigit() != true

    /** Whether [text] is only one of the words of [thing]. */
    fun isOnly(context: Context, thing: String, text: String): Boolean = SearchQuery.fold(text.trim()) in all(context)[thing]?.folded.orEmpty()

    /** All there are, with the things that have them. */
    fun written(context: Context): Map<String, List<String>> = all(context).mapValues { it.value.written }

    private fun all(context: Context): Map<String, Words> {
        val stored = KiboPrefs.prefs(context).getString(key, null).orEmpty()
        read.let { (from, words) -> if (from == stored) return words }
        val words = stored.split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            if (fields.size < 2) null else fields[0] to Words(fields.drop(1))
        }.toMap()
        read = stored to words
        return words
    }

    private fun store(context: Context, words: Map<String, List<String>>) = KiboPrefs.prefs(context).edit()
        .putString(key, words.filterValues { it.isNotEmpty() }.entries.joinToString(ENTRY_SEP) { (thing, some) -> (listOf(thing) + some).joinToString(SEP) })
        .apply()

    companion object {
        private const val MAX_WORDS = 50
        const val MAX_LENGTH = 40
        private val SPACES = Regex("\\s+")
    }
}
