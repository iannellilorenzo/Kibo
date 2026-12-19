package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KiboDictionaryLoader
import com.iannox.kibo.KiboPrefs
import com.iannox.kibo.SwipeTrust
import com.iannox.kibo.TrustStore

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

    /** A [word] Kibo stopped writing by itself: autocorrect, or swipes that write [swipedAs] instead. */
    data class Held(val word: String, val swipedAs: String? = null)

    fun heldWords(context: Context): List<Held> =
        TrustStore.corrections.held(context).map { Held(it) } + SwipeTrust.held(context).map { Held(it.word, it.meant) }

    fun release(context: Context, held: Held) =
        if (held.swipedAs == null) TrustStore.corrections.restore(context, held.word)
        else SwipeTrust.restore(context, SwipeTrust.Swap(held.word, held.swipedAs))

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

    fun keep(context: Context, word: String) = KiboPrefs.addKeptWords(context, listOf(word))

    fun forget(context: Context, words: Collection<String>) = KiboPrefs.forgetLearnedWords(context, words)

    fun forgetAll(context: Context) {
        KiboPrefs.clearLearnedWords(context)
        TrustStore.corrections.clear(context)
        SwipeTrust.clear(context)
    }

    /** The preferences all of this is stored in, which a backup may carry as they are. */
    internal val storedIn = listOf(
        KiboPrefs.KEY_LEARNED_WORDS, KiboPrefs.KEY_WORD_HISTORY, KiboPrefs.KEY_BLOCKED_WORDS,
        KiboPrefs.KEY_KEPT_WORDS, TrustStore.corrections.prefKey, SwipeTrust.store.prefKey
    )

    /**
     * Adds what another phone [saved], by preference: merging the same backup twice changes nothing
     * more. Returns how many of its learned words are known now; [applyToEngine] has to follow.
     */
    internal fun merge(context: Context, saved: Map<String, String>): Int {
        saved[KiboPrefs.KEY_WORD_HISTORY]?.let { KiboPrefs.mergeWordHistory(context, it) }
        saved[KiboPrefs.KEY_BLOCKED_WORDS]?.let {
            KiboPrefs.setBlockedWords(context, KiboPrefs.parseWordLines(it) + KiboPrefs.getBlockedWords(context))
        }
        saved[KiboPrefs.KEY_KEPT_WORDS]?.let { KiboPrefs.addKeptWords(context, KiboPrefs.parseWordLines(it)) }
        for (store in listOf(TrustStore.corrections, SwipeTrust.store)) {
            saved[store.prefKey]?.let { store.merge(context, it) }
        }
        return saved[KiboPrefs.KEY_LEARNED_WORDS]?.let { KiboPrefs.mergeLearnedWords(context, it) } ?: 0
    }

    /** Rebuilds the engine, which still holds the boosts of forgotten words. */
    fun applyToEngine(context: Context, onComplete: (() -> Unit)? = null) =
        KiboDictionaryLoader.reloadAllAsync(context, onComplete)
}
