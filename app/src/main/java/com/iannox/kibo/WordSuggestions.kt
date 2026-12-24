package com.iannox.kibo

import android.content.Context
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary

/** What writing shows above the keys, and asks of them. Host tests, with no views, replace it. */
interface WritingBar {
    val lastGlideTrace: GlideSampleRecorder.Trace?
    fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean = false)
    fun getPrimarySuggestion(): String?
    fun removeSuggestion(word: String)
    fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String> = emptyList())
    fun announceHeld(held: LearnedVocabulary.Held, onUndo: () -> Unit)
    fun getTapCoordsForWordLength(wordLen: Int): Pair<FloatArray, FloatArray>
    fun clearLetterTaps()
    fun updateShiftVisuals()
}

/**
 * Keeps the suggestion bar in step with the text before the cursor: corrections and completions of
 * the word there, a shortcut's text, or the words likely to come next.
 */
internal class WordSuggestions(
    private val context: Context,
    private val engine: WritingEngine,
    private val bar: () -> WritingBar?,
    private val glidedWord: GlidedWord,
    /** Whether the user just took back this correction (second) of the word (first). */
    private val isDeclined: (String, String) -> Boolean,
    private val textBefore: () -> String
) {
    var field = WritingField()

    private var syncedWord = ""
    private var syncedToken = ""
    private var syncedContext = ""
    private var syncedLangs = emptyList<String>()
    private var syncedCorrection: String? = null
    private var followed: Pair<List<String>, String>? = null

    /** Makes the next [sync] recompute the bar. */
    fun forget() {
        syncedWord = ""
        syncedToken = ""
        syncedContext = ""
        syncedLangs = emptyList()
        syncedCorrection = null
    }

    /** The word is done, or gone: nothing to suggest until the next key. */
    fun reset() {
        forget()
        glidedWord.clear()
        bar()?.clearLetterTaps()
        bar()?.updateSuggestions(emptyList())
    }

    fun refresh() {
        forget()
        sync()
    }

    fun sync() {
        if (field.literal) {
            bar()?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }

        val languages = KiboPrefs.getWritingLanguages(context)
        val before = textBefore()
        val token = before.takeLastWhile { !it.isWhitespace() }
        val word = TextScan.wordAtEnd(before)
        // The bar keeps a glide's alternatives until its word gets its space.
        val glided = glidedWord.ends(before)
        followSentence(languages, if (glided) before else before.dropLast(word.length))
        // Swipes follow the sentence even with no suggestions to show.
        if (!KiboPrefs.SUGGESTIONS_ENABLED.get(context)) {
            bar()?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }
        if (glided) return

        // Next words depend on the shift state too, and cost little: only typed words are cached.
        val wordBefore = TextScan.wordContext(before, word.length)
        if (word.isNotEmpty() && word == syncedWord && token == syncedToken && wordBefore == syncedContext &&
            languages == syncedLangs
        ) return
        syncedWord = word
        syncedToken = token
        syncedContext = wordBefore
        syncedLangs = languages
        syncedCorrection = null

        glidedWord.clear()
        val shortcutMatch = PersonalWords.matchShortcut(context, token, languages)
        if (shortcutMatch != null) {
            bar()?.updateSuggestions(listOf(shortcutMatch.word, token), willAutoReplace = true)
            return
        }

        if (word.isEmpty()) {
            bar()?.clearLetterTaps()
            bar()?.updateSuggestions(nextWords(before), willAutoReplace = false)
            return
        }

        val predictions = predict(word, wordBefore)
        val top = predictions.firstOrNull()
        syncedCorrection = correction(word, token) { top }

        // As on Gboard: the typed word on the left, the word Space will write in the middle.
        val finalSlots = if (top != null && !top.equals(word, ignoreCase = true)) {
            (listOf(top, word) + predictions.drop(1)).distinctBy { it.lowercase() }.take(3)
        } else {
            predictions
        }
        // An emoji the word names takes the right slot, as Gboard's emoji suggestions do.
        val emoji = if (field.kind == FieldKind.TEXT && KiboPrefs.EMOJI_SUGGESTIONS.get(context)) {
            languages.firstNotNullOfOrNull { EmojiData.emojiFor(context, it, word) }?.let { EmojiData.toned(context, it) }
        } else {
            null
        }
        val slots = if (emoji == null) finalSlots else List(2) { finalSlots.getOrElse(it) { "" } } + emoji
        bar()?.updateSuggestions(slots, willAutoReplace = syncedCorrection != null)
    }

    /** Once a word: what the sentence is in only matters with several languages, and changes with its words. */
    private fun followSentence(languages: List<String>, recent: String) {
        // The engine forgets the sentence when the languages change, so going back to them starts over.
        val next = if (languages.size < 2) null else languages to recent
        if (next == followed) return
        followed = next
        if (next != null) engine.safeFollowSentence(recent)
    }

    /**
     * What ending [word], the last of [token], writes in its place, if anything. The one place that
     * decides it: what the bar announced is what Space writes.
     */
    fun correctionOf(word: String, token: String): String? =
        if (word == syncedWord && token == syncedToken) syncedCorrection else correction(word, token) { bestFor(word) }

    private fun correction(word: String, token: String, best: () -> String?): String? {
        if (!field.autoCorrectAllowed ||
            !KiboPrefs.SUGGESTIONS_ENABLED.get(context) ||
            !KiboPrefs.AUTO_CORRECT_ENABLED.get(context) ||
            TextScan.isInsideToken(word, token)
        ) return null
        val isPronoun = isEnglishPronoun(word)
        // A letter on its own is too little to correct, but for the accent it lacks ("non e").
        val isBareE = word.equals("e", ignoreCase = true)
        if (word.length < 2 && !isPronoun && !isBareE) return null
        return best()?.takeIf {
            (!isBareE || it.equals("è", ignoreCase = true)) &&
                (isPronoun || AutoCorrections.changes(word, it)) &&
                !isDeclined(word, it) &&
                TrustStore.corrections.mayWrite(context, it)
        }
    }

    /** English "i" on its own is always "I", as on Gboard. Beside Italian it may as well be the article. */
    private fun isEnglishPronoun(word: String): Boolean {
        if (word != "i") return false
        val languages = KiboPrefs.getWritingLanguages(context)
        return languages.first() == "EN" && "IT" !in languages
    }

    /** The word [typed] most likely stands for. The bar has it, while it still belongs to this word. */
    private fun bestFor(typed: String): String? =
        bar()?.getPrimarySuggestion()?.takeIf { syncedWord == typed }
            ?: predict(typed, TextScan.wordContext(textBefore(), typed.length)).firstOrNull()

    /** The other readings of what was typed where [rec] now stands. */
    fun alternativesTo(rec: AutoCorrections.Record): List<String> =
        engine.safePredictWord(rec.original, unknownTaps(rec.original), unknownTaps(rec.original), rec.prevWord, 4).filter {
            it.isNotBlank() && !it.equals(rec.replacement, ignoreCase = true) && !it.equals(rec.original, ignoreCase = true)
        }.take(2)

    private fun predict(word: String, prevWord: String): List<String> {
        val (tapXs, tapYs) = bar()?.getTapCoordsForWordLength(word.length) ?: (unknownTaps(word) to unknownTaps(word))
        val words = engine.safePredictWord(word, tapXs, tapYs, prevWord, 3).filter { it.isNotBlank() }
        return if (isEnglishPronoun(word)) listOf("I") + words.filterNot { it.equals("I", ignoreCase = true) } else words
    }

    private fun unknownTaps(word: String) = FloatArray(word.length) { -1f }

    /**
     * Gboard-style next words once a word is done: after a space, or at the start of the text.
     * Not in addresses, and not where the app asks for no personal learning.
     */
    private fun nextWords(before: String): List<String> {
        if (!field.learningAllowed || field.kind != FieldKind.TEXT) return emptyList()
        if (before.isNotEmpty() && !before.last().isWhitespace()) return emptyList()
        val capitalize = engine.getShiftState() > KrustBridge.SHIFT_OFF
        return engine.safePredictNextWords(TextScan.previousWord(before, skip = 0), 3).map {
            if (capitalize) it.replaceFirstChar(Char::uppercaseChar) else it
        }
    }
}
