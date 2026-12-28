package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.KiboPrefs.SEP
import com.iannox.kibo.writing.GlidedWord

/**
 * Which of two words a swipe fits the user means, learned from the swiped words they replaced.
 * Counted per pair: a word deleted because the user changed their mind says nothing against it.
 */
internal object SwipeTrust {
    /** [word] is what Kibo would write, [meant] what it writes instead. */
    data class Swap(val word: String, val meant: String)

    val store = TrustStore("swipe_doubts")

    private fun key(word: String, meant: String) = word + SEP + meant

    /** The [readings] of a swipe, led by the one the user keeps putting in place of the first. */
    fun bestFirst(context: Context, readings: List<String>): List<String> =
        meantFirst(readings) { word, meant -> !store.mayWrite(context, key(word, meant)) }

    fun onWritten(context: Context, glide: GlidedWord.Glide) {
        for (other in glide.readings) store.onWritten(context, key(glide.word, other))
    }

    /**
     * [meant] took the place of [wrong]. Only a word the swipe also fitted tells how to read it.
     * Returns the swap when this is what starts it.
     */
    fun onReplaced(context: Context, wrong: GlidedWord.Glide, meant: String): Swap? {
        if (!wrong.mayHaveMeant(meant)) return null
        val swapped = store.onUndone(context, key(wrong.word, meant))
        // Had the two been swapped because of earlier replacements, this one speaks against it.
        store.onWritten(context, key(meant, wrong.word))
        return if (swapped) Swap(wrong.word, meant) else null
    }

    fun held(context: Context): List<Swap> =
        store.held(context).map { Swap(it.substringBefore(SEP), it.substringAfter(SEP)) }

    fun restore(context: Context, swap: Swap) = store.restore(context, key(swap.word, swap.meant))

    fun clear(context: Context) = store.clear(context)

    fun meantFirst(readings: List<String>, isSwapped: (word: String, meant: String) -> Boolean): List<String> {
        val top = readings.firstOrNull() ?: return readings
        val meant = readings.drop(1).firstOrNull { isSwapped(top, it) } ?: return readings
        return listOf(meant) + (readings - meant)
    }
}
