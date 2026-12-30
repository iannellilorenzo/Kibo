package com.iannox.kibo.writing

import android.content.Context
import android.view.inputmethod.InputConnection
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.PersonalWords

/** What the parts of [WordWriter] share: the text at the cursor, and what they last did to it. */
internal class WritingState(
    val context: Context,
    val engine: WritingEngine,
    private val bar: () -> WritingBar?,
    val keys: () -> TypedKeys?,
    val connection: () -> InputConnection?,
    private val followed: () -> TextSelection?
) {
    val corrections = AutoCorrections(CorrectionSpans::at) { rec ->
        if (rec != null) showRevertOptions(rec) else bar()?.setAutoCorrectRevertCandidate(null)
    }
    val glidedWord = GlidedWord()
    val glideReview = GlideReview(context, engine)
    val softSpaces = SoftSpaces()
    val lists = ListLines()
    val learning = WordLearning(context, engine, ::announce)
    val suggestions = WordSuggestions(
        context, engine, bar, keys, glidedWord,
        isDeclined = learning::isDeclined, keepsBare = learning::keepsBare, textBefore = { textBefore() },
        textAfter = { connection()?.let(::textAfter).orEmpty() }
    )
    var field = WritingField()
        set(value) {
            field = value
            suggestions.field = value
        }

    // Set by a correction and cleared by the next key, so only an immediate Backspace undoes it.
    var undoArmed = false

    /** Asked of the field: as a tap opens the keyboard, EditorInfo still has the cursor from before it. */
    fun cursorIn(ic: InputConnection): Int? = TextSelection.of(ic, followed())?.end

    /**
     * Mirrors the editor's caps mode into the one-shot shift wherever the cursor lands: after a
     * tap into the text, a deletion back to a sentence start, or text the keyboard committed.
     */
    fun updateAutoShift() {
        if (!WritingSettings.AUTO_CAPS.get(context)) return
        val ic = connection()
        val capitalize = field.capsRequest != 0 &&
            (ic?.let(lists::startsWithCapital) ?: ((ic?.getCursorCapsMode(field.capsRequest) ?: 0) != 0))
        if (engine.setAutoShift(capitalize)) keys()?.updateShiftVisuals()
    }

    /** By default as far back as both the bar and Space read, so that they see the same token. */
    fun textBefore(length: Int = 64): String = connection()?.getTextBeforeCursor(length, 0)?.toString().orEmpty()

    fun textAfter(ic: InputConnection): String = ic.getTextAfterCursor(64, 0)?.toString().orEmpty()

    /** The word before the cursor once the last [skip] chars are ignored; "" at a sentence start. */
    fun previousWord(skip: Int): String = TextScan.previousWord(textBefore(), skip)

    /** The word and the token at the end of [before], what is before the cursor. */
    fun wordAndToken(before: String): Pair<String, String> =
        TextScan.wordAtEnd(before) to before.takeLastWhile { !it.isWhitespace() }

    fun shortcutFor(token: String) = PersonalWords.matchShortcut(context, token, LanguageSettings.getWritingLanguages(context))

    /** Kibo just stopped writing a word by itself: the bar says so, in case that was not meant. */
    private fun announce(held: LearnedVocabulary.Held) {
        bar()?.announceHeld(held) {
            LearnedVocabulary.release(context, held)
            suggestions.refresh()
        }
    }

    /** The pill to restore the original, beside the other readings of what was typed. */
    private fun showRevertOptions(rec: AutoCorrections.Record) {
        suggestions.forget()
        bar()?.setAutoCorrectRevertCandidate(rec.original, suggestions.alternativesTo(rec))
    }
}
