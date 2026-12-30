package com.iannox.kibo.writing

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWords
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.learning.SwipeTrust
import com.iannox.kibo.learning.TrustStore
import com.iannox.kibo.learning.WritingStats
import com.iannox.kibo.learning.WritingStats.Stat
import com.iannox.kibo.words.PersonalWords

/**
 * What the words written in a field teach Kibo, and what taking them back unteaches. [onHeld] hears
 * of a word Kibo just stopped writing by itself.
 */
internal class WordLearning(
    private val context: Context,
    private val engine: WritingEngine,
    private val onHeld: (LearnedVocabulary.Held) -> Unit
) {
    var allowed = true
        private set

    /** The words written since the field was entered. */
    private val written = HashSet<String>()

    /** Deleted whole by the user, all in the same place; the word written there may tell what the swipes meant. */
    private val deletedGlides = ArrayList<GlidedWord.Glide>()
    private var deletedAt = 0L

    /** The taps of [typed], written or corrected to [meant]. */
    private class Tapped(val typed: String, val meant: String, val xs: FloatArray, val ys: FloatArray)

    /** Those of the last word, which teach once the next one shows that it stays. */
    private var tapped: Tapped? = null

    /** Undone by Backspace right after it was made, so the next Space keeps its original. */
    private var undoneCorrection: AutoCorrections.Record? = null

    /** Taken back by Backspace or from the bar: not to be made again on the word being written. */
    private var declined: AutoCorrections.Record? = null

    /** Words the user kept without an accent in this field: what comes after one says nothing against them. */
    private val keptBare = HashSet<String>()

    fun keepsBare(word: String): Boolean = word.lowercase() in keptBare

    fun keepBare(word: String) {
        keptBare += word.lowercase()
    }

    /** The user wants the original of [rec] left as it is from now on, whatever else Kibo may learn here. */
    fun addToDictionary(rec: AutoCorrections.Record) {
        addToDictionary(rec.original, startsSentence = rec.prevWord.isEmpty())
    }

    /** Whether [word], shown on the bar, is a single one that no dictionary has. */
    fun isNew(word: String): Boolean = word.none(Char::isWhitespace) && word.any(Char::isLetter) && !engine.safeIsInDictionary(ownPart(word))

    /** Adds [word], shown on the bar, and returns it as it was added. */
    fun addSuggested(word: String, startsSentence: Boolean): String {
        restoreIfRemoved(word)
        val own = ownPart(word)
        // Behind an article, a capital is no longer that of the sentence.
        return addToDictionary(own, startsSentence && own == word)
    }

    fun takeFromDictionary(word: String) {
        PersonalWords.list(context).find { it.word.equals(word, ignoreCase = true) }?.let { PersonalWords.delete(context, it.id) }
    }

    /** "Acqua" of "dell'Acqua": the engine knows the word, not what is elided before it. */
    private fun ownPart(word: String) = word.takeLast(engine.safeLearnableWord(word).length)

    private fun addToDictionary(written: String, startsSentence: Boolean): String {
        // The capital that starts a sentence is not the word's own.
        val word = if (startsSentence) written.replaceFirstChar(Char::lowercaseChar) else written
        if (PersonalWords.list(context).none { it.word.equals(word, ignoreCase = true) }) PersonalWords.addOrUpdate(context, word)
        engine.safeAddPersonalWord(word, KrustBridge.LANG_MASK_ALL)
        return word
    }

    private fun decline(rec: AutoCorrections.Record) {
        declined = rec.ofLastWord()
        LateAccent.givenIn(rec)?.let(::keepBare)
    }

    /** The word a correction was just undone on, not to be corrected again. */
    val insistedWord: String? get() = undoneCorrection?.original

    /** Whether [correction] of [typed] is the one just undone: on the same word, or on it typed further. */
    fun isDeclined(typed: String, correction: String): Boolean {
        val taken = declined ?: return false
        return typed == taken.original ||
            (correction.equals(taken.replacement, ignoreCase = true) && taken.wasWrong(typed))
    }

    fun startField(allowed: Boolean) {
        settleTaps()
        this.allowed = allowed
        written.clear()
        keptBare.clear()
        undoneCorrection = null
        declined = null
        deletedGlides.clear()
        GlideSampleRecorder.flush(context)
    }

    /** Counted by the same rule as learning: nothing in passwords, nor in incognito. */
    fun count(stat: Stat, by: Int = 1) {
        if (allowed) WritingStats.count(context, stat, by)
    }

    fun onWritten(prevWord: String, word: String, boost: Int) {
        if (!allowed) return
        LearnedWords.record(context, word, boost, engine)
        recordPair(prevWord, word, 1)
        noteWritten(word)
    }

    // A shortcut may write several words, and only the last comes before the next one.
    private fun noteWritten(word: String) {
        written += word.substringAfterLast(' ').lowercase()
    }

    /**
     * What the field already held says nothing of how the user writes: it may be someone else's, or
     * have been written in incognito. Single letters are never noted, and give nothing away.
     */
    private fun knows(prevWord: String) = prevWord.length < 2 || prevWord.lowercase() in written

    private fun recordPair(prevWord: String, word: String, delta: Int) {
        if (knows(prevWord)) LearnedWords.recordPair(context, prevWord, word, delta, engine)
    }

    /** The word tapped as [typed] at [taps], its xs and ys, ended as [meant]. */
    fun onTapped(typed: String, meant: String, taps: Pair<FloatArray, FloatArray>?) {
        settleTaps()
        if (!allowed || taps == null || typed.length != meant.length) return
        tapped = Tapped(typed, meant, taps.first, taps.second)
    }

    private fun settleTaps() {
        if (LearningSettings.TAP_HABITS_LEARNED.get(context)) tapped?.run { engine.safeLearnTaps(typed, meant, xs, ys) }
        tapped = null
    }

    /** A correction Kibo made, or a word picked from the bar, was written: trust in it grows. */
    fun onChosenWritten(prevWord: String, word: String, boost: Int) {
        onWritten(prevWord, word, boost)
        count(Stat.WORDS)
        count(if (boost == CORRECTED) Stat.CORRECTED else Stat.PICKED)
        if (allowed) TrustStore.corrections.onWritten(context, word)
    }

    fun onGlided(glide: GlidedWord.Glide, trace: GlideSampleRecorder.Trace?) {
        onWritten(glide.prevWord, glide.word, GLIDED)
        count(Stat.WORDS)
        count(Stat.SWIPED)
        if (!allowed) return
        SwipeTrust.onWritten(context, glide)
        if (trace != null && LearningSettings.GLIDE_RECORDING.get(context)) {
            GlideSampleRecorder.begin(context, if (knows(glide.prevWord)) glide.prevWord else "", glide.word, trace)
        }
    }

    /** The word a glide wrote is gone, having served its purpose: what it taught and its sample go too. */
    fun onGlideDropped(glide: GlidedWord.Glide) {
        unlearnGlide(glide)
        count(Stat.WORDS, by = -1)
        count(Stat.SWIPED, by = -1)
        GlideSampleRecorder.discard()
    }

    /** The user deleted the word a glide wrote, perhaps because it was read wrong. */
    fun onGlideDeleted(glide: GlidedWord.Glide) {
        onGlideDropped(glide)
        if (deletedGlides.any { it.prevWord != glide.prevWord }) deletedGlides.clear()
        deletedGlides += glide
        deletedAt = System.currentTimeMillis()
    }

    /** Whether a swipe after the word [before] is likely another try at one just deleted. */
    fun isSwipedAgain(before: () -> String): Boolean =
        deletedGlides.isNotEmpty() && System.currentTimeMillis() - deletedAt < SWIPED_AGAIN_MS && deletedGlides[0].prevWord == before()

    /** The [readings] of a swipe drawn again: those deleted were not meant, and go behind the others. */
    fun untriedFirst(readings: List<String>): List<String> =
        readings.sortedBy { reading -> deletedGlides.any { it.word.equals(reading, ignoreCase = true) } }

    /** The user picked [word] from the bar in place of the one a glide wrote. */
    fun onGlideSwapped(replaced: GlidedWord.Glide, word: String) {
        unlearnGlide(replaced)
        if (allowed) {
            onSwipeReplaced(replaced, word)
            GlideSampleRecorder.relabel(word)
        }
        restoreIfRemoved(word)
        onWritten(replaced.prevWord, word, PICKED)
        count(Stat.PICKED)
    }

    private fun unlearnGlide(glide: GlidedWord.Glide) {
        if (!allowed) return
        recordPair(glide.prevWord, glide.word, -1)
        LearnedWords.unlearn(context, glide.word, GLIDED, engine)
    }

    /** Kibo put another word in place of [glide]: only a guess, so neither of the two teaches anything. */
    fun onGlideRevised(glide: GlidedWord.Glide) {
        unlearnGlide(glide)
        GlideSampleRecorder.discard()
    }

    /** [word] was written and kept after [prevWord], perhaps where glided words were deleted. */
    fun settleDeletedGlide(prevWord: String, word: String) {
        if (allowed) deletedGlides.filter { it.prevWord == prevWord }.forEach { onSwipeReplaced(it, word) }
        deletedGlides.clear()
    }

    private fun onSwipeReplaced(wrong: GlidedWord.Glide, meant: String) {
        SwipeTrust.onReplaced(context, wrong, meant)?.let { onHeld(LearnedVocabulary.Held(it.word, it.meant)) }
    }

    /** Backspace right after [rec]: whether it was wrong shows once the word is written. */
    fun onCorrectionUndone(rec: AutoCorrections.Record) {
        tapped = null
        unlearnCorrection(rec)
        count(Stat.UNDONE)
        // Being written again, it counts once it ends.
        count(Stat.WORDS, by = -1)
        undoneCorrection = rec.ofLastWord()
        decline(rec)
    }

    /** The word a correction was undone on ended as [written], which tells whether it was wrong. */
    fun settleUndoneCorrection(written: String) {
        declined = null
        val undone = undoneCorrection ?: return
        undoneCorrection = null
        if (allowed && undone.wasWrong(written)) distrustCorrection(undone.replacement)
    }

    /** The word went into a shortcut or an address, which says nothing about the correction. */
    fun dropUndoneCorrection() {
        declined = null
        undoneCorrection = null
    }

    /** The user put [word] in place of [rec] later on: its original if [reverting], or another reading. */
    fun onCorrectionReplaced(rec: AutoCorrections.Record, word: String, reverting: Boolean) {
        tapped = null
        unlearnCorrection(rec)
        count(Stat.UNDONE)
        if (reverting) decline(rec)
        if (allowed) {
            distrustCorrection(rec.replacement)
            if (reverting) {
                LearnedWords.record(context, word, INSISTED, engine)
                noteWritten(word)
            } else {
                onWritten(rec.prevWord, word, PICKED)
            }
        }
        restoreIfRemoved(word)
    }

    /** What writing the correction taught goes with it, or each wrong one would make the next likelier. */
    private fun unlearnCorrection(rec: AutoCorrections.Record) {
        if (!allowed) return
        recordPair(rec.prevWord, rec.replacement, -1)
        LearnedWords.unlearn(context, rec.replacement, CORRECTED, engine)
    }

    private fun distrustCorrection(word: String) {
        if (TrustStore.corrections.onUndone(context, word)) onHeld(LearnedVocabulary.Held(word))
    }

    /** A removed suggestion goes for good; the bar's Undo or Settings > Learned words bring it back. */
    fun remove(word: String) {
        // The engine knows "acqua", not the "dell'acqua" the bar showed.
        LearnedVocabulary.removeFromSuggestions(context, engine.safeLearnableWord(word), engine)
    }

    fun restore(word: String) = LearnedVocabulary.restore(context, listOf(engine.safeLearnableWord(word)), engine)

    /** Picking or reverting to a removed word is a clear sign the user wants it back. */
    fun restoreIfRemoved(word: String) {
        if (LearnedVocabulary.isRemoved(context, engine.safeLearnableWord(word))) restore(word)
    }

    /** What learning a word adds to its frequency, by how clearly the user meant it. */
    companion object {
        const val TYPED = 80
        const val CORRECTED = 150
        const val GLIDED = 200
        const val PICKED = 250
        const val INSISTED = 500

        /** Later than this after deleting a word, the same one may well be wanted again. */
        private const val SWIPED_AGAIN_MS = 20_000L
    }
}
