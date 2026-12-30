package com.iannox.kibo.writing

import android.content.Context
import android.text.format.DateFormat
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.answers.AnswerSettings
import com.iannox.kibo.answers.Conversions
import com.iannox.kibo.answers.Dates
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.answers.Sums
import com.iannox.kibo.answers.TimeZones
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.ClipCompletion
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.emoji.EmojiNames
import com.iannox.kibo.emoji.EmojiWords
import com.iannox.kibo.keyboard.FieldKind
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.TrustStore
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.PersonalWords
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.util.Locale

/** What writing shows above the keys. Host tests, with no views, replace it. */
interface WritingBar {
    fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean = false)
    /** Beside the words, by the names of their files. */
    fun offerStickers(names: List<String>)
    /** The same: those there was no room for among the words. */
    fun offerEmoji(emoji: List<String>)
    /** The same: the pinned clips that what is written starts. */
    fun offerClips(clips: List<ClipCompletion>)
    /** Beside them, for the phone's clock. */
    fun offerReminder(reminder: Reminders.Reminder?)
    fun removeSuggestion(word: String)
    fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String> = emptyList())
    /** Beside the words, the [original] of the correction just made; null once it is too late. [written] is on the bar but in the text already. */
    fun offerUndo(original: String?, written: String? = null)
    fun announceHeld(held: LearnedVocabulary.Held, onUndo: () -> Unit)
}

/** What can be done with a word of the suggestion bar, beyond picking it. */
interface SuggestionActions {
    /** The words there is no room for on the bar, best first. */
    fun moreSuggestions(): List<String>
    fun removeSuggestion(word: String)
    fun undoRemoving(word: String)

    /** Whether [word] is one no dictionary has yet. */
    fun canAddToDictionary(word: String): Boolean

    /** Returns [word] as it was added, without what the sentence put on it. */
    fun addToDictionary(word: String): String

    /** The engine goes on knowing it until it reads the dictionaries again. */
    fun undoAdding(word: String)
}

/** What can be done with the correction the cursor is on. */
interface CorrectionActions {
    fun revertCorrection()

    /** The same for the correction just made, with the cursor still right after it. */
    fun undoLastCorrection()

    /** Another reading of the word, or any of the suggested ones, is what was meant. */
    fun onSuggestionPicked(chosenWord: String)

    /** Puts the original back, among the words that are never corrected. */
    fun keepOriginal()
    fun deleteCorrection()

    /** It is right, and no longer asked about. */
    fun dismissCorrection()

    /** Nothing was chosen: it is offered again the next time. */
    fun leaveCorrection()
}

/** What writing asks of the keys the words came from. */
interface TypedKeys {
    val lastGlideTrace: GlideSampleRecorder.Trace?
    /** Up to [max] words the last swipe may be, best first. */
    fun readLastGlide(prevWord: String, max: Int): List<String>
    fun getTapCoordsForWordLength(wordLen: Int): Pair<FloatArray, FloatArray>
    fun clearLetterTaps()
    fun updateShiftVisuals()

    /** From the symbols or the numpad opened over the letters: a field for numbers keeps its own. */
    fun backToLetters()
}

/**
 * Keeps the suggestion bar in step with the text before the cursor: corrections and completions of
 * the word there, a shortcut's text, or the words likely to come next.
 */
internal class WordSuggestions(
    private val context: Context,
    private val engine: WritingEngine,
    private val bar: () -> WritingBar?,
    private val keys: () -> TypedKeys?,
    private val glidedWord: GlidedWord,
    /** Whether the user just took back this correction (second) of the word (first). */
    private val isDeclined: (String, String) -> Boolean,
    /** Whether the user keeps this word without the accent it seems to lack. */
    private val keepsBare: (String) -> Boolean,
    private val textBefore: () -> String,
    private val textAfter: () -> String
) {
    var field = WritingField()

    private var syncedBefore: String? = null
    private var syncedLangs = emptyList<String>()
    private var syncedCorrection: Correction? = null
    private var followed: Pair<List<String>, String>? = null

    /** The word before the cursor, if it was picked from the bar without a space: it is written and learned already. */
    var picked: String? = null

    /** What the bar shows of the last glide. */
    private var glideReadings = emptyList<String>()
    private var caseOffer: CaseOffer? = null

    /** [text] is the word at the cursor in another case, offered while [before] is what comes before it. */
    private class CaseOffer(val before: String, val text: String)

    /** [text] takes the place of [original], the end of what is before the cursor. */
    class Correction(val original: String, val text: String)

    /** Makes the next [sync] recompute the bar. */
    fun forget() {
        syncedBefore = null
        syncedLangs = emptyList()
        syncedCorrection = null
        caseOffer = null
    }

    /** The word is done, or gone: nothing to suggest until the next key. */
    fun reset() {
        forget()
        picked = null
        glidedWord.clear()
        keys()?.clearLetterTaps()
        bar()?.offerStickers(emptyList())
        bar()?.offerEmoji(emptyList())
        bar()?.offerClips(emptyList())
        bar()?.offerReminder(null)
        bar()?.updateSuggestions(emptyList())
    }

    fun refresh() {
        forget()
        sync()
    }

    fun sync() {
        val before = textBefore()
        offerBeside(before)
        if (field.literal) {
            bar()?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }

        val languages = LanguageSettings.getWritingLanguages(context)
        // The app may tell only now of the letter typed before Shift.
        if (caseOffer?.before == before) return
        caseOffer = null
        val token = before.takeLastWhile { !it.isWhitespace() }
        val word = TextScan.wordAtEnd(before)
        // The bar keeps a glide's alternatives until its word gets its space.
        val glided = glidedWord.ends(before)
        followSentence(languages, if (glided) before else before.dropLast(word.length))
        // Swipes follow the sentence even with no suggestions to show.
        if (!SuggestionSettings.SUGGESTIONS_ENABLED.get(context)) {
            bar()?.updateSuggestions(emptyList(), willAutoReplace = false)
            return
        }
        if (glided) return

        // Next words depend on the shift state too, and cost little: only typed words are cached.
        if (word.isNotEmpty() && before == syncedBefore && languages == syncedLangs) return
        syncedBefore = before
        syncedLangs = languages
        syncedCorrection = null

        glidedWord.clear()
        bar()?.offerEmoji(emojiAfterSpace(before, languages))
        val shortcutMatch = PersonalWords.matchShortcut(context, token, languages)
        when {
            shortcutMatch != null -> bar()?.updateSuggestions(listOf(shortcutMatch.word, token), willAutoReplace = true)
            word.isEmpty() -> {
                if (isAskingEmoji(before)) EmojiData.preloadNames(context, languages)
                suggestAfterWord(before)
            }
            askedEmoji(before) == null || !suggestEmoji(listOf(word)) -> suggestFor(word, before, languages)
        }
    }

    // Never without the bar: a second colon takes what it shows.
    private val findsEmoji
        get() = field.kind == FieldKind.TEXT && SuggestionSettings.SUGGESTIONS_ENABLED.get(context) && SuggestionSettings.EMOJI_BY_NAME.get(context)

    /** Whether the name of an emoji may follow [before], as after " :". */
    fun isAskingEmoji(before: String): Boolean = findsEmoji && EmojiNames.isAsking(before)

    /** The start of the name of an emoji the user asks for at the end of [before], as in ":cuo". */
    fun askedEmoji(before: String): String? = if (findsEmoji) EmojiNames.askedAtEnd(before) else null

    /** The first of those offered for [name]. */
    fun emojiNamed(name: String): String? =
        EmojiData.startingWith(context, LanguageSettings.getWritingLanguages(context), name, limit = 1).firstOrNull()

    /** Offers the emoji that [names], the likeliest first, may be the start of; false if there are none. */
    private fun suggestEmoji(names: List<String>): Boolean {
        val languages = LanguageSettings.getWritingLanguages(context)
        val emoji = names.asSequence()
            .flatMap { EmojiData.startingWith(context, languages, it, MAX_ASKED_EMOJI) }
            .distinct().take(MAX_ASKED_EMOJI).toList()
        if (emoji.isEmpty()) return false
        bar()?.updateSuggestions(emoji)
        return true
    }

    private fun suggestAfterWord(before: String) {
        keys()?.clearLetterTaps()
        // Not only sums: "10 m2" ends with no word either.
        val worked = workedOut(before)
        bar()?.updateSuggestions(if (worked == null) nextWords(before) else listOfNotNull(worked.result.trim(), worked.equation?.trim()))
    }

    /** For the [word] being typed, at the end of [before]. */
    private fun suggestFor(word: String, before: String, languages: List<String>) {
        conversionSlots(word, before)?.let {
            bar()?.updateSuggestions(it)
            return
        }

        val predictions = predict(word, before)
        val correction = correction(before) { predictions.firstOrNull() }
        syncedCorrection = correction
        val top = correction?.text ?: predictions.firstOrNull()

        // As on Gboard: the typed word on the left, the word Space will write in the middle.
        val finalSlots = if (top != null && !top.equals(word, ignoreCase = true)) {
            (listOf(top, word) + predictions).distinctBy { it.lowercase() }.take(3)
        } else {
            predictions
        }
        // An emoji the word names takes the right slot, as Gboard's emoji suggestions do.
        val emoji = emojiFor(word, before, languages)
        val slots = if (emoji.isEmpty()) finalSlots else List(2) { finalSlots.getOrElse(it) { "" } } + emoji.first()
        bar()?.offerEmoji(emoji.drop(1))
        bar()?.updateSuggestions(slots, willAutoReplace = correction != null)
    }

    private fun emojiFor(word: String, before: String, languages: List<String>): List<String> {
        if (field.kind != FieldKind.TEXT || !SuggestionSettings.EMOJI_SUGGESTIONS.get(context)) return emptyList()
        return EmojiWords.emojiFor(context, word, before, languages).take(MAX_EMOJI)
    }

    /** The word is done, but its emoji are still at hand until the next one, beside the words likely to follow. */
    private fun emojiAfterSpace(before: String, languages: List<String>): List<String> {
        if (!before.endsWith(' ') || !SuggestionSettings.EMOJI_AFTER_SPACE.get(context)) return emptyList()
        return emojiFor(TextScan.wordAtEnd(before.dropLast(1)), before, languages)
    }

    /** Beside the swiped word go all of its emoji: each of the other readings is worth its slot. */
    fun offerGlidedEmoji() {
        val before = textBefore()
        val word = TextScan.wordAtEnd(before)
        bar()?.offerEmoji(if (word.isEmpty()) emptyList() else emojiFor(word, before, LanguageSettings.getWritingLanguages(context)))
    }

    /** What goes beside the words, by what is [before] the cursor. */
    private fun offerBeside(before: String) {
        bar()?.offerStickers(calledStickers(before))
        bar()?.offerClips(startedClips(before))
        bar()?.offerReminder(reminderEnding(before))
    }

    private fun reminderEnding(before: String): Reminders.Reminder? {
        if (field.kind != FieldKind.TEXT || AnswerSettings.ALARMS.get(context) == AnswerSettings.ALARMS_NEVER) return null
        return Reminders.endOf(before, LocalDateTime.now())
    }

    private fun startedClips(before: String): List<ClipCompletion> {
        val least = ClipboardSettings.CLIP_COMPLETION.get(context)
        if (least == 0 || field.kind == FieldKind.PASSWORD) return emptyList()
        // In the middle of a word nothing is being started. Asked last, for it asks the app.
        return ClipCompletion.of(before, ClipboardHistory.pinnedClips(context), least, ClipboardSettings.CLIP_NAMES.get(context))
            .takeUnless { it.isNotEmpty() && textAfter().firstOrNull()?.isLetterOrDigit() == true }.orEmpty()
    }

    private fun calledStickers(before: String): List<String> {
        if (field.kind != FieldKind.TEXT || field.pictures.isEmpty() || !SuggestionSettings.STICKER_SUGGESTIONS.get(context)) return emptyList()
        // The start of a longer word is not the word.
        if (textAfter().firstOrNull()?.isLetterOrDigit() == true) return emptyList()
        val asked = StickerWords.askedAtEnd(context, before)
        val called = if (asked != null) Stickers.startingWith(context, asked) else Stickers.calledBy(context, before)
        return called.filter { Stickers.kindToSend(it, field.pictures) != null }.take(MAX_STICKERS)
    }

    /** The words a swipe reads as, the one it wrote first. */
    fun showGlided(readings: List<String>) {
        val before = textBefore()
        offerBeside(before)
        caseOffer = null
        glideReadings = readings
        if (askedEmoji(before) != null && suggestEmoji(readings)) return
        offerGlidedEmoji()
        bar()?.updateSuggestions(conversionSlots(readings.first(), before) ?: readings, willAutoReplace = false)
    }

    /** The swiped word is now in the case of [like], and so are the others it may be swapped for. */
    fun recaseGlided(like: String) {
        glideReadings = glideReadings.map { TextCase.like(like, it) }
    }

    val offersCase: Boolean get() = caseOffer != null

    fun isCaseOffer(word: String): Boolean = caseOffer?.text == word

    /** Offers [text], the word at the cursor in another case. What Space would correct stays beside it. */
    fun offerCase(text: String) {
        val before = textBefore()
        val correction = if (glidedWord.ends(before)) null else correctionOf(before)?.text
        caseOffer = CaseOffer(before, text)
        bar()?.updateSuggestions(listOfNotNull(text, correction).distinct(), willAutoReplace = false)
    }

    /** Back to what the bar showed before the offer. */
    fun endCaseOffer() {
        refresh()
        if (glidedWord.ends(textBefore())) showGlided(glideReadings)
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
     * What ending the word [before] the cursor writes in its place, if anything. The one place that
     * decides it: what the bar announced is what Space writes. Another [separator] may tell more.
     */
    fun correctionOf(before: String, separator: String = " "): Correction? {
        val announced =
            if (before == syncedBefore) syncedCorrection
            else correction(before) { predict(TextScan.wordAtEnd(before), before).firstOrNull() }
        return announced ?: accentBefore(separator, before)
    }

    /** "è li" may go on with "vedo"; "è li." does not. */
    private fun accentBefore(separator: String, before: String): Correction? {
        val word = TextScan.wordAtEnd(before)
        if (!mayCorrect(word, before) || keepsBare(word) ||
            !LateAccent.lacksBefore(separator, word, before, LanguageSettings.getWritingLanguages(context))
        ) return null
        return Correction(word, LateAccent.accented(word)).takeIf(::mayMake)
    }

    private fun mayCorrect(word: String, before: String): Boolean =
        word.isNotEmpty() && word != picked &&
            field.autoCorrectAllowed &&
            SuggestionSettings.SUGGESTIONS_ENABLED.get(context) &&
            WritingSettings.AUTO_CORRECT_ENABLED.get(context) &&
            !TextScan.isInsideToken(word, before.takeLastWhile { !it.isWhitespace() }) &&
            // "60 mph" is no misspelled word.
            measureEnding(before) == null

    private fun correction(before: String, best: () -> String?): Correction? {
        val word = TextScan.wordAtEnd(before)
        if (!mayCorrect(word, before)) return null
        val isPronoun = isEnglishPronoun(word)
        // A letter on its own is too little to correct, but for the accent it lacks ("non e").
        val isBareE = word.equals("e", ignoreCase = true)
        if (word.length < 2 && !isPronoun && !isBareE) return null
        val better = best()?.takeIf {
            (!isBareE || it.equals("è", ignoreCase = true)) && (isPronoun || AutoCorrections.changes(word, it))
        }?.let { Correction(word, it) }?.takeIf(::mayMake)
        return withLateAccent(before.dropLast(word.length), word, better?.text ?: word) ?: better
    }

    private fun mayMake(correction: Correction) =
        !isDeclined(correction.original, correction.text) && TrustStore.corrections.mayWrite(context, correction.text)

    /** [written], in place of [word], together with the word before it if it shows that one lacks its accent. */
    private fun withLateAccent(before: String, word: String, written: String): Correction? {
        val bare = LateAccent.lacking(before, written, LanguageSettings.getWritingLanguages(context)) ?: return null
        if (keepsBare(bare.trimEnd())) return null
        return Correction(bare + word, LateAccent.accented(bare) + written).takeIf {
            mayMake(it) && !LearnedVocabulary.isRemoved(context, it.text)
        }
    }

    /** English "i" on its own is always "I", as on Gboard. Beside Italian it may as well be the article. */
    private fun isEnglishPronoun(word: String): Boolean {
        if (word != "i") return false
        val languages = LanguageSettings.getWritingLanguages(context)
        return languages.first() == "EN" && "IT" !in languages
    }

    /** The other readings of what was typed where [rec] now stands. Two words have none. */
    fun alternativesTo(rec: AutoCorrections.Record): List<String> {
        if (' ' in rec.original) return emptyList()
        return readingsOf(rec, 4).filter { !it.equals(rec.original, ignoreCase = true) }.take(2)
    }

    private fun readingsOf(rec: AutoCorrections.Record, max: Int): List<String> =
        engine.safePredictWord(rec.original, unknownTaps(rec.original), unknownTaps(rec.original), rec.prevWord, max)
            .filter { it.isNotBlank() && !it.equals(rec.replacement, ignoreCase = true) }

    /** What else could stand where the bar's words would go; [correction] is the one at the cursor, if any. */
    fun more(correction: AutoCorrections.Record?): List<String> {
        val before = textBefore()
        val glide = glidedWord.atEndOf(before)
        val word = TextScan.wordAtEnd(before)
        return when {
            correction != null -> readingsOf(correction, MAX_MORE)
            glide != null -> {
                val readings = keys()?.readLastGlide(glide.prevWord, MAX_MORE).orEmpty()
                // Unless Shift had a part in it, each word has the case it comes with.
                if (glide.word in readings) readings else readings.map { TextCase.like(glide.word, it) }
            }
            word.isEmpty() -> nextWords(before, MAX_MORE)
            else -> predict(word, before, MAX_MORE)
        }
    }

    /** The readings of [word], which ends [before]. */
    private fun predict(word: String, before: String, max: Int = 3): List<String> {
        val prevWord = TextScan.wordContext(before, word.length)
        val (tapXs, tapYs) = keys()?.getTapCoordsForWordLength(word.length) ?: (unknownTaps(word) to unknownTaps(word))
        val words = engine.safePredictWord(word, tapXs, tapYs, prevWord, max).filter { it.isNotBlank() }
        return if (isEnglishPronoun(word)) listOf("I") + words.filterNot { it.equals("I", ignoreCase = true) } else words
    }

    private val commaDecimals: Boolean get() = LanguageSettings.getActiveLanguage(context) != "EN"

    /** The sum [before] the cursor ends with, for the bar to work out. */
    private fun sumEnding(before: String): Sums.Sum? {
        if (field.kind != FieldKind.TEXT || !AnswerSettings.SUMS.get(context)) return null
        return Sums.endOf(before, commaDecimals)
    }

    /** The measure [before] the cursor ends with, for the bar to put in the other system. */
    private fun conversionEnding(before: String): Sums.Sum? {
        val setting = AnswerSettings.CONVERSIONS.get(context)
        if (field.kind != FieldKind.TEXT || setting == AnswerSettings.CONVERT_NOTHING) return null
        return Conversions.endOf(before, commaDecimals, toImperial = setting == AnswerSettings.CONVERT_BOTH_WAYS)
    }

    /** The day [before] the cursor ends with, for the bar to tell its date. */
    private fun dateEnding(before: String): Sums.Sum? {
        if (field.kind != FieldKind.TEXT || !AnswerSettings.DATES.get(context)) return null
        return Dates.endOf(before, LocalDate.now(), LanguageSettings.getWritingLanguages(context), monthFirst = Locale.getDefault().country == "US")
    }

    /** The time somewhere else [before] the cursor ends with, for the bar to tell what it is here. */
    private fun zoneEnding(before: String): Sums.Sum? {
        if (field.kind != FieldKind.TEXT || !AnswerSettings.TIME_ZONES.get(context)) return null
        return TimeZones.endOf(before, ZonedDateTime.now(), LanguageSettings.getWritingLanguages(context), DateFormat.is24HourFormat(context))
    }

    private fun measureEnding(before: String): Sums.Sum? = (conversionEnding(before) ?: dateEnding(before) ?: zoneEnding(before))
        // The rest of "5 pound|s" would stay behind what takes its place.
        ?.takeUnless { textAfter().firstOrNull()?.isLetter() == true }

    /** The [word] a measure, a day or a time ends with stays first: only a pick converts it. */
    private fun conversionSlots(word: String, before: String): List<String>? =
        measureEnding(before)?.let { listOf(word, it.equation.orEmpty().trim(), it.result) }

    /** What the bar worked out from the end of the text, if anything. */
    fun workedOut(before: String): Sums.Sum? = sumEnding(before) ?: measureEnding(before)

    private fun unknownTaps(word: String) = FloatArray(word.length) { -1f }

    /**
     * Gboard-style next words once a word is done: after a space, or at the start of the text.
     * Not among numbers, not in addresses, and not where the app asks for no personal learning.
     */
    private fun nextWords(before: String, max: Int = 3): List<String> {
        if (!field.learningAllowed || field.kind != FieldKind.TEXT || field.isNumeric) return emptyList()
        if (before.isNotEmpty() && !before.last().isWhitespace()) return emptyList()
        val wanted = SuggestionSettings.NEXT_WORDS.get(context)
        if (wanted == SuggestionSettings.NEXT_WORDS_NEVER) return emptyList()
        // An empty field has nothing to go by, and in the shared row the tools are worth more there.
        val everyones = wanted == SuggestionSettings.NEXT_WORDS_EVERYONES && before.isNotBlank()
        val capitalize = engine.getShiftState() > KrustBridge.SHIFT_OFF
        return engine.safePredictNextWords(TextScan.previousWord(before, skip = 0), max, everyones).map {
            if (capitalize) it.replaceFirstChar(Char::uppercaseChar) else it
        }
    }

    private companion object {
        /** More would leave the words no room. */
        const val MAX_STICKERS = 2
        const val MAX_ASKED_EMOJI = 3
        const val MAX_EMOJI = 3
        const val MAX_MORE = 18
    }
}
