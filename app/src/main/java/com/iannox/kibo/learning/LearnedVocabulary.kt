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

    fun contains(context: Context, word: String): Boolean {
        val key = word.trim().lowercase()
        return key in KiboPrefs.getLearnedWords(context) || key in KiboPrefs.getWordHistoryUses(context)
    }

    fun forget(context: Context, words: Collection<String>) = KiboPrefs.forgetLearnedWords(context, words)

    fun forgetAll(context: Context) = KiboPrefs.clearLearnedWords(context)

    /** Rebuilds the engine, which still holds the boosts of forgotten words. */
    fun applyToEngine(context: Context, onComplete: (() -> Unit)? = null) =
        KiboDictionaryLoader.reloadAllAsync(context, onComplete)
}
