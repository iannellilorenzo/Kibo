package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KiboDictionaryLoader
import com.iannox.kibo.KiboPrefs

/**
 * The words Kibo learned from the user: frequency boosts from committed words plus the
 * word-pair history that drives glide context. Both are forgotten together.
 */
object LearnedVocabulary {

    data class Entry(val word: String, val uses: Int)

    /** Most used first; words learned before pair tracking existed (0 uses) follow, newest first. */
    fun entries(context: Context): List<Entry> {
        val uses = KiboPrefs.getWordHistoryUses(context)
        val words = LinkedHashSet<String>()
        words.addAll(KiboPrefs.getLearnedWords(context).keys.reversed())
        words.addAll(uses.keys)
        return words.map { Entry(it, uses[it] ?: 0) }.sortedByDescending { it.uses }
    }

    /** Removed words, newest first. */
    fun removedWords(context: Context): List<String> = KiboPrefs.getBlockedWords(context).reversed()

    fun isRemoved(context: Context, word: String): Boolean =
        word.trim().lowercase() in KiboPrefs.getBlockedWords(context)

    /**
     * Stops suggesting [word] anywhere. Forgetting alone is not enough: a dictionary word would
     * keep coming back, so the engine also skips it until [restore].
     */
    fun removeFromSuggestions(context: Context, word: String) {
        val key = word.trim().lowercase()
        forget(context, listOf(key))
        KiboPrefs.setBlockedWords(context, KiboPrefs.getBlockedWords(context) + key)
    }

    fun restore(context: Context, words: Collection<String>) {
        val keys = words.mapTo(HashSet()) { it.trim().lowercase() }
        KiboPrefs.setBlockedWords(context, KiboPrefs.getBlockedWords(context) - keys)
    }

    /** Words the user kept as written: never flagged as likely typos again. */
    fun keptWords(context: Context): Set<String> = KiboPrefs.getKeptWords(context)

    fun keep(context: Context, word: String) = KiboPrefs.addKeptWord(context, word)

    fun forget(context: Context, words: Collection<String>) = KiboPrefs.forgetLearnedWords(context, words)

    fun forgetAll(context: Context) = KiboPrefs.clearLearnedWords(context)

    /** Rebuilds the engine, which still holds the boosts of forgotten words. */
    fun applyToEngine(context: Context, onComplete: (() -> Unit)? = null) =
        KiboDictionaryLoader.reloadAllAsync(context, onComplete)
}
