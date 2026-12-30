package com.iannox.kibo.writing

import android.content.Context
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.TrustStore

/**
 * The last swiped word, read once more when the word after it is known: another of its readings takes
 * its place if it goes with that one so much better that it leaves no doubt.
 */
internal class GlideReview(private val context: Context, private val engine: WritingEngine) {
    /** [glide] should have been [meant]. */
    class Revision(val glide: GlidedWord.Glide, val meant: String)

    private class Swipe(val glide: GlidedWord.Glide, val trace: GlideSampleRecorder.Trace)

    private var last: Swipe? = null

    /** [glide], drawn as [trace], was just written. */
    fun await(glide: GlidedWord.Glide, trace: GlideSampleRecorder.Trace?) {
        last = trace?.let { Swipe(glide, it) }
    }

    /** The user had a say in the word, or it has been read again already. */
    fun clear() {
        last = null
    }

    /**
     * Something was deleted: unless what is left [before] the cursor is the word, or it and the start of the
     * next, the word went too. Written again, it is the user's.
     */
    fun onDeleted(before: () -> String) {
        val word = last?.glide?.word ?: return
        val left = before()
        if (!endsWithWord(left, word) && !endsWithWord(left.dropLast(TextScan.wordAtEnd(left).length).removeSuffix(" "), word)) clear()
    }

    private fun endsWithWord(text: String, word: String): Boolean =
        text.endsWith(word) && text.getOrNull(text.length - word.length - 1)?.isLetterOrDigit() != true

    /** What the swiped word should have been, if it comes right before [typed] at the end of [before]. [typed] ends as [next]. */
    fun revise(before: String, typed: String, next: String): Revision? {
        val swipe = last ?: return null
        clear()
        val word = swipe.glide.word
        if (typed.isEmpty() || !endsWithWord(before, "$word $typed")) return null
        if (!GlideSettings.REVISE_GLIDE.get(context) || !WritingSettings.AUTO_CORRECT_ENABLED.get(context)) return null
        val others = swipe.glide.readings.filterNot { it.equals(word, ignoreCase = true) }
        if (others.isEmpty()) return null
        val better = engine.safeReviseGlide(swipe.trace.xs, swipe.trace.ys, swipe.glide.prevWord, word, others, next) ?: return null
        val meant = TextCase.like(word, better)
        return if (TrustStore.corrections.mayWrite(context, meant)) Revision(swipe.glide, meant) else null
    }
}
