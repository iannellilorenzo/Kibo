package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.ui.SearchQuery

/** The words, or short phrases, that offer each of the [Stickers] as they are written. */
internal object StickerWords {
    private const val KEY = "sticker_words"
    private const val MAX_WORDS = 50
    const val MAX_LENGTH = 40

    private class Words(val written: List<String>) {
        /** As they are compared. */
        val folded = written.map(SearchQuery::fold)
    }

    /** What is stored and what it says: asked at every key, it is read again only once changed. */
    @Volatile
    private var read = "" to emptyMap<String, Words>()

    fun of(context: Context, sticker: String): List<String> = all(context)[sticker]?.written.orEmpty()

    /** Those in a list the user wrote. */
    fun parse(list: String): List<String> = list.split(',', ';', '\n')
        .map { cleanEntryField(it.replace(SPACES, " ")).take(MAX_LENGTH).trim() }
        // An accent by itself folds to nothing, which every text ends with.
        .filter { SearchQuery.fold(it).isNotEmpty() }
        .distinctBy(SearchQuery::fold)
        .take(MAX_WORDS)

    /** Those all of [stickers] have. */
    fun shared(context: Context, stickers: Collection<String>): List<String> =
        stickers.map { of(context, it) }.reduceOrNull { shared, words -> shared.filter(words::contains) }.orEmpty()

    /** Puts [words] in the place of the ones [stickers] [shared]: those only some of them have stay. */
    fun replaceShared(context: Context, stickers: Collection<String>, words: List<String>) {
        val before = shared(context, stickers)
        set(context, stickers.associateWith { of(context, it) - before.toSet() + words })
    }

    @Synchronized
    fun set(context: Context, words: Map<String, List<String>>) =
        store(context, written(context) + words.mapValues { (_, some) -> some.distinctBy(SearchQuery::fold) })

    @Synchronized
    fun forget(context: Context, stickers: Collection<String>) =
        store(context, written(context) - stickers.toSet())

    /** The stickers whose words end the text [before] the cursor, maybe with a space after them. */
    fun calledBy(context: Context, before: String): List<String> {
        val all = all(context)
        if (all.isEmpty()) return emptyList()
        // One character more than any word, to tell where it starts.
        val end = SearchQuery.fold(before.removeSuffix(" ").takeLast(MAX_LENGTH + 1))
        return all.filterValues { words -> words.folded.any { end.endsWithWord(it) } }.keys.toList()
    }

    private fun String.endsWithWord(word: String) = endsWith(word) && getOrNull(lastIndex - word.length)?.isLetterOrDigit() != true

    /** Whether [text] is only one of the words of [sticker]. */
    fun isOnly(context: Context, sticker: String, text: String): Boolean = SearchQuery.fold(text.trim()) in all(context)[sticker]?.folded.orEmpty()

    private fun written(context: Context): Map<String, List<String>> = all(context).mapValues { it.value.written }

    private fun all(context: Context): Map<String, Words> {
        val stored = KiboPrefs.prefs(context).getString(KEY, null).orEmpty()
        read.let { (from, words) -> if (from == stored) return words }
        val words = stored.split(ENTRY_SEP).mapNotNull { entry ->
            val fields = entry.split(SEP)
            if (fields.size < 2) null else fields[0] to Words(fields.drop(1))
        }.toMap()
        read = stored to words
        return words
    }

    private fun store(context: Context, words: Map<String, List<String>>) = KiboPrefs.prefs(context).edit()
        .putString(KEY, words.filterValues { it.isNotEmpty() }.entries.joinToString(ENTRY_SEP) { (sticker, some) -> (listOf(sticker) + some).joinToString(SEP) })
        .apply()

    private val SPACES = Regex("\\s+")
}
