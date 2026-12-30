package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.LearningEngine
import com.iannox.kibo.words.KiboDictionaryLoader

/**
 * The words Kibo learned from the user: frequency boosts from committed words plus the
 * word-pair history that drives glide context. Both are forgotten together.
 */
object LearnedVocabulary {

    data class Entry(val word: String, val uses: Int)

    /** Most used first; words learned before pair tracking existed (0 uses) follow, newest first. */
    fun entries(context: Context): List<Entry> {
        val uses = LearnedWords.uses(context)
        val words = LinkedHashSet<String>()
        words.addAll(LearnedWords.words(context).keys.reversed())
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
    fun removedWords(context: Context): List<String> = LearnedWords.blocked(context).reversed()

    fun isRemoved(context: Context, word: String): Boolean =
        word.trim().lowercase() in LearnedWords.blocked(context)

    /**
     * Stops suggesting [word] anywhere. Forgetting alone is not enough: a dictionary word would
     * keep coming back, so the engine also skips it until [restore].
     */
    fun removeFromSuggestions(context: Context, word: String, engine: LearningEngine = KrustBridge) {
        val key = word.trim().lowercase()
        forget(context, listOf(key))
        LearnedWords.setBlocked(context, LearnedWords.blocked(context) + key, engine)
    }

    fun restore(context: Context, words: Collection<String>, engine: LearningEngine = KrustBridge) {
        val keys = words.mapTo(HashSet()) { it.trim().lowercase() }
        LearnedWords.setBlocked(context, LearnedWords.blocked(context) - keys, engine)
    }

    /** Words the user kept as written: never flagged as likely typos again. */
    fun keptWords(context: Context): Set<String> = LearnedWords.kept(context)

    fun keep(context: Context, word: String) = LearnedWords.keep(context, listOf(word))

    fun forget(context: Context, words: Collection<String>) = LearnedWords.forget(context, words)

    fun forgetAll(context: Context) {
        LearnedWords.clear(context)
        TrustStore.corrections.clear(context)
        SwipeTrust.clear(context)
    }

    /** The preferences all of this is stored in, which a backup may carry as they are. */
    internal val storedIn = listOf(
        LearnedWords.KEY_WORDS, LearnedWords.KEY_HISTORY, LearnedWords.KEY_BLOCKED,
        LearnedWords.KEY_KEPT, TrustStore.corrections.prefKey, SwipeTrust.store.prefKey
    )

    /**
     * Adds what another phone [saved], by preference: merging the same backup twice changes nothing
     * more. Returns how many of its learned words are known now; [applyToEngine] has to follow.
     */
    internal fun merge(context: Context, saved: Map<String, String>, engine: LearningEngine = KrustBridge): Int {
        saved[LearnedWords.KEY_HISTORY]?.let { LearnedWords.mergeHistory(context, it) }
        saved[LearnedWords.KEY_BLOCKED]?.let {
            LearnedWords.setBlocked(context, LearnedWords.parseLines(it) + LearnedWords.blocked(context), engine)
        }
        saved[LearnedWords.KEY_KEPT]?.let { LearnedWords.keep(context, LearnedWords.parseLines(it)) }
        for (store in listOf(TrustStore.corrections, SwipeTrust.store)) {
            saved[store.prefKey]?.let { store.merge(context, it) }
        }
        return saved[LearnedWords.KEY_WORDS]?.let { LearnedWords.mergeWords(context, it) } ?: 0
    }

    /** How many learned words there are in what another phone [saved]. */
    internal fun count(saved: Map<String, String>): Int = saved[LearnedWords.KEY_WORDS]?.let { LearnedWords.wordsIn(it).size } ?: 0

    /** Rebuilds the engine, which still holds the boosts of forgotten words. */
    fun applyToEngine(context: Context, onComplete: (() -> Unit)? = null) =
        KiboDictionaryLoader.reloadAllAsync(context, onComplete)
}
