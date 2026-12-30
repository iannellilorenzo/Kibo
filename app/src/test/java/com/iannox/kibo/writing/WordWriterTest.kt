package com.iannox.kibo.writing

import android.text.InputType
import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.WritingEngine
import com.iannox.kibo.answers.AnswerSettings
import com.iannox.kibo.answers.Dates
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.answers.TimeZones
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.ClipCompletion
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.emoji.EmojiWords
import com.iannox.kibo.keyboard.FieldKind
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWords
import com.iannox.kibo.learning.SwipeTrust
import com.iannox.kibo.learning.TrustStore
import com.iannox.kibo.learning.WritingStats
import com.iannox.kibo.pictures.PictureSender
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.words.Languages
import com.iannox.kibo.words.PersonalWord
import com.iannox.kibo.words.PersonalWords
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Types, swipes and picks words in a text field as the keyboard would, one key at a time. */
class WordWriterTest {
    private lateinit var context: FakeContext
    private lateinit var text: FakeTextField
    private lateinit var writer: WordWriter
    private val engine = FakeEngine()
    private val bar = FakeBar()

    @get:Rule
    val files = TemporaryFolder()

    private class FakeEngine : WritingEngine {
        /** What the engine reads in a typed word, best first. */
        val readings = HashMap<String, List<String>>()
        val next = HashMap<String, List<String>>()
        var shift = KrustBridge.SHIFT_OFF

        override fun safePredictWord(typedWord: String, tapXs: FloatArray, tapYs: FloatArray, prevWord: String, maxResults: Int) =
            (readings["$prevWord ${typedWord.lowercase()}"] ?: readings[typedWord.lowercase()] ?: listOf(typedWord)).take(maxResults).toTypedArray()
        /** Those everyone writes, after the user's in [next]. */
        val everyones = HashMap<String, List<String>>()
        override fun safePredictNextWords(prevWord: String, maxResults: Int, everyones: Boolean) =
            (next[prevWord].orEmpty() + if (everyones) this.everyones[prevWord].orEmpty() else emptyList()).take(maxResults).toTypedArray()
        val followed = ArrayList<String>()
        override fun safeFollowSentence(recent: String) {
            followed += recent
        }
        /** What a swiped word should have been, by it and the word after it. */
        val revised = HashMap<String, String>()
        override fun safeReviseGlide(
            xs: FloatArray, ys: FloatArray, prevWord: String, written: String, others: List<String>, next: String
        ) = revised["${written.lowercase()} ${next.lowercase()}"]?.takeIf { it in others }
        /** Each word whose taps were learned, after what was typed for it. */
        val tapped = ArrayList<String>()
        override fun safeLearnTaps(typed: String, meant: String, tapXs: FloatArray, tapYs: FloatArray) {
            tapped += "$typed>$meant"
        }
        override fun getShiftState() = shift
        override fun setAutoShift(capitalize: Boolean): Boolean {
            if (capitalize || shift != KrustBridge.SHIFT_ONCE) return false
            shift = KrustBridge.SHIFT_OFF
            return true
        }
        var action = 0
        override fun getImeAction() = action
        override fun safeLearnableWord(word: String) = word.substringAfterLast('\'')
        override fun safeLearnWord(word: String, boost: Int) = Unit
        val personal = ArrayList<String>()
        override fun safeAddPersonalWord(word: String, langMask: Int) {
            personal += word
        }
        val dictionary = HashSet<String>()
        override fun safeIsInDictionary(word: String) = word.lowercase() in dictionary
        override fun safeUnlearnWord(word: String, boost: Int) = Unit
        override fun safeRecordWordHistory(prevWord: String, word: String, delta: Int) = Unit
        override fun safeSetBlockedWords(words: Collection<String>) = Unit
    }

    private class FakeBar : WritingBar, TypedKeys {
        var shown = emptyList<String>()
        var replaces = false
        var stickers = emptyList<String>()
        var clips = emptyList<ClipCompletion>()
        var reminder: Reminders.Reminder? = null
        var original: String? = null
        var others = emptyList<String>()
        var held: LearnedVocabulary.Held? = null
        lateinit var undoHeld: () -> Unit

        override val lastGlideTrace = GlideSampleRecorder.Trace(FloatArray(2), FloatArray(2), "", FloatArray(0), FloatArray(0))
        var lastSwipe = emptyList<String>()
        override fun readLastGlide(prevWord: String, max: Int) = lastSwipe.take(max)
        override fun updateSuggestions(candidates: List<String>, willAutoReplace: Boolean) {
            shown = candidates
            replaces = willAutoReplace
        }
        override fun offerStickers(names: List<String>) {
            stickers = names
        }
        var emoji = emptyList<String>()
        override fun offerEmoji(emoji: List<String>) {
            this.emoji = emoji
        }
        override fun offerClips(clips: List<ClipCompletion>) {
            this.clips = clips
        }
        override fun offerReminder(reminder: Reminders.Reminder?) {
            this.reminder = reminder
        }
        override fun removeSuggestion(word: String) {
            shown = shown - word
        }
        override fun setAutoCorrectRevertCandidate(originalWord: String?, alternatives: List<String>) {
            original = originalWord
            others = alternatives
        }
        /** What the bar offers to put back, and what of its words is in the text already. */
        var undo: String? = null
        var written: String? = null
        override fun offerUndo(original: String?, written: String?) {
            undo = original
            this.written = written
        }
        override fun announceHeld(held: LearnedVocabulary.Held, onUndo: () -> Unit) {
            this.held = held
            undoHeld = onUndo
        }
        override fun getTapCoordsForWordLength(wordLen: Int) = FloatArray(wordLen) to FloatArray(wordLen)
        override fun clearLetterTaps() = Unit
        override fun updateShiftVisuals() = Unit
        var timesBackToLetters = 0
        override fun backToLetters() {
            timesBackToLetters++
        }
    }

    @Before
    fun setUp() {
        context = FakeContext(File("unused"))
        // Kept in memory for the whole process: without this they would outlive the test that filled them.
        LearnedWords.clear(context)
        TrustStore.corrections.clear(context)
        SwipeTrust.clear(context)
        WritingStats.clear(context)
        PersonalWords.list(context).forEach { PersonalWords.delete(context, it.id) }
        FakePreferences.edit().putString("active_language_code", "EN").apply()
        set("emoji_suggestions", false)
        set("emoji_by_name", false)
        writer = WordWriter(context, engine, CursorEditor {}, { bar }, { bar }, { text }) { word, _ -> word }
        engine.readings["teh"] = listOf("the", "tea", "ten")
        openField()
    }

    private fun set(key: String, on: Boolean) = FakePreferences.edit().putBoolean(key, on).apply()

    private fun openField(initial: String = "|", field: WritingField = WritingField()) {
        text = FakeTextField(initial).apply { extracts = true }
        writer.startField(field)
        writer.showField()
    }

    /** The editor reports where the cursor went after every edit, as Android does. */
    private fun edit(action: () -> Unit) {
        val before = cursor()
        action()
        if (cursor() != before) writer.onSelectionChanged(before, before, cursor(), cursor())
    }

    private fun cursor() = text.toString().indexOf('|')
    private fun type(keys: String) = keys.forEach { edit { writer.onKey(KrustBridge.ACTION_COMMIT_CHAR, it.code) } }
    private fun backspace() = edit { writer.onKey(KrustBridge.ACTION_BACKSPACE, 0) }
    private fun deleteWord() = edit { writer.onKey(KrustBridge.ACTION_DELETE_WORD, 0) }
    private fun enter() = edit { writer.onKey(KrustBridge.ACTION_ENTER, 0) }
    private fun pick(word: String) = edit { writer.onSuggestionPicked(word) }
    private fun glide(vararg words: String, shift: Int = KrustBridge.SHIFT_OFF) =
        edit { writer.onGlide(words.toList(), initialCharCommitted = false, shiftState = shift, isFinal = true) }
    private fun shift(state: Int): Boolean {
        engine.shift = state
        return writer.onShiftPressed()
    }
    private fun tapAt(position: Int) = edit { text.setSelection(position, position) }

    private fun shows(expected: String) = assertEquals(expected, text.toString())
    private fun learned() = LearnedWords.words(context).keys
    private fun uses(word: String) = LearnedWords.uses(context)[word] ?: 0

    private fun counted() = WritingStats.of(context, days = 1).values.toList()

    @Test
    fun everyWordCountsOnceHoweverItIsWritten() {
        type("a teh cat, ")
        assertEquals("typed", listOf(3, 0, 0, 1, 0), counted())
        glide("home", "hole")
        assertEquals("swiped", listOf(4, 1, 0, 1, 0), counted())
        pick("hole")
        assertEquals("swapped", listOf(4, 1, 1, 1, 0), counted())
        backspace()
        assertEquals("deleted", listOf(3, 0, 1, 1, 0), counted())
        type("teh ")
        backspace()
        assertEquals("undone", listOf(3, 0, 1, 2, 1), counted())
        type(" ")
        assertEquals("kept", listOf(4, 0, 1, 2, 1), counted())
        type("te")
        pick("te")
        assertEquals("picked", listOf(5, 0, 2, 2, 1), counted())
    }

    @Test
    fun aRevertedCorrectionLeavesItsWordCounted() {
        type("teh ")
        tapAt(1)
        writer.revertCorrection()
        assertEquals(listOf(1, 0, 0, 1, 1), counted())
    }

    @Test
    fun nothingIsCountedWhereNothingIsLearnedOrWhenTurnedOff() {
        openField(field = WritingField(learningAllowed = false))
        type("one ")
        openField()
        set("writing_stats_enabled", false)
        type("two ")
        assertEquals(listOf(0, 0, 0, 0, 0), counted())
    }

    @Test
    fun thePinnedTextBeingWrittenIsOffered() {
        context = FakeContext(files.root)
        writer = WordWriter(context, engine, CursorEditor {}, { bar }, { bar }, { text }) { word, _ -> word }
        ClipboardHistory.recordText(context, "nome@example.com")
        ClipboardHistory.togglePin(context, ClipboardHistory.entries(context).single().id)
        openField()
        type("no")
        assertEquals(emptyList<ClipCompletion>(), bar.clips)
        type("m")
        assertEquals(listOf(ClipCompletion("nome@example.com", 3)), bar.clips)
        type("i ")
        assertEquals(emptyList<ClipCompletion>(), bar.clips)
        openField("nom|i")
        assertEquals("inside a word", emptyList<ClipCompletion>(), bar.clips)
        openField("nom|", WritingField(FieldKind.PASSWORD))
        assertEquals(emptyList<ClipCompletion>(), bar.clips)
        ClipboardSettings.CLIP_COMPLETION.set(context, 0)
        openField("nom|")
        assertEquals(emptyList<ClipCompletion>(), bar.clips)
    }

    @Test
    fun aWordOffersItsStickerWhereItCanBeSent() {
        context = FakeContext(files.root)
        writer = WordWriter(context, engine, CursorEditor {}, { bar }, { bar }, { text }) { word, _ -> word }
        File(Stickers.folder(context), "1.webp").writeText("")
        StickerWords.set(context, mapOf("1.webp" to listOf("ciao"), "gone.webp" to listOf("ciao")))
        val chat = WritingField(pictures = listOf("image/webp"))
        openField(field = chat)
        type("cia")
        assertEquals(emptyList<String>(), bar.stickers)
        type("o")
        assertEquals(listOf("1.webp"), bar.stickers)
        type("n")
        assertEquals(emptyList<String>(), bar.stickers)
        openField("oh |", chat)
        glide("ciao")
        assertEquals(listOf("1.webp"), bar.stickers)
        openField("ciao|ne", chat)
        assertEquals("not a word by itself", emptyList<String>(), bar.stickers)
        for (field in listOf(WritingField(), WritingField(pictures = listOf("text/plain")), WritingField(FieldKind.PASSWORD, pictures = chat.pictures))) {
            openField("ciao|", field)
            assertEquals(emptyList<String>(), bar.stickers)
        }
        set("sticker_suggestions", false)
        openField("ciao|", chat)
        assertEquals(emptyList<String>(), bar.stickers)
    }

    @Test
    fun aColonOffersTheStickersOfAWordStillBeingWritten() {
        context = FakeContext(files.root)
        writer = WordWriter(context, engine, CursorEditor {}, { bar }, { bar }, { text }) { word, _ -> word }
        for (name in listOf("1.webp", "2.webp")) File(Stickers.folder(context), name).writeText("")
        StickerWords.set(context, mapOf("1.webp" to listOf("miagolio"), "2.webp" to listOf("gatto miao")))
        val chat = WritingField(pictures = listOf("image/webp"))
        openField("ciao |", chat)
        type("mia")
        assertEquals("no colon", emptyList<String>(), bar.stickers)
        openField("ciao |", chat)
        type(":m")
        assertEquals("a smiley", emptyList<String>(), bar.stickers)
        type("ia")
        assertEquals(listOf("1.webp", "2.webp"), bar.stickers.sorted())
        type("g")
        assertEquals(listOf("1.webp"), bar.stickers)
        set("sticker_by_name", false)
        openField(":miag|", chat)
        assertEquals(emptyList<String>(), bar.stickers)
    }

    @Test
    fun aStickerAskedForWithAColonTakesItsPlace() {
        val pictures = PictureSender(context) { null }
        StickerWords.set(context, mapOf("1.webp" to listOf("miao")))
        openField("ciao :mia|")
        assertTrue(pictures.dropCallingWord(text, "1.webp"))
        shows("ciao |")
        openField("ciao miao|")
        assertFalse("part of what is written", pictures.dropCallingWord(text, "1.webp"))
        openField("miao|")
        assertTrue(pictures.dropCallingWord(text, "1.webp"))
        shows("|")
        set("sticker_replaces_word", false)
        openField("miao|")
        assertFalse(pictures.dropCallingWord(text, "1.webp"))
        openField(":miao|")
        assertTrue("a colon is there for nothing else", pictures.dropCallingWord(text, "1.webp"))
    }

    @Test
    fun aSwipedWordThatOnlyCalledAStickerTeachesNothing() {
        glide("hello")
        assertTrue("hello" in learned())
        val glided = writer.takeGlided(text)
        writer.interrupt()
        text.deleteSurroundingText("hello".length, 0)
        writer.onCallingWordDropped(glided)
        assertFalse("hello" in learned())
        assertEquals(listOf(0, 0, 0, 0, 0), counted())
    }

    @Test
    fun theEmojiOfAWordStayUntilTheNextOne() {
        withoutEmojiFiles()
        set("emoji_suggestions", true)
        EmojiWords.set(context, mapOf("🤷" to listOf("boh"), "🤔" to listOf("boh")))
        type("boh ")
        assertEquals(listOf("🤷", "🤔"), bar.emoji)
        type("a")
        assertEquals(emptyList<String>(), bar.emoji)
        openField("boh |no")
        pick("🤔")
        shows("boh 🤔 |no")
        assertEquals(emptyList<String>(), bar.emoji)
        set("emoji_after_space", false)
        openField("boh |")
        assertEquals(emptyList<String>(), bar.emoji)
    }

    @Test
    fun theEmojiPickedMostForAWordComesFirst() {
        withoutEmojiFiles()
        set("emoji_suggestions", true)
        EmojiWords.set(context, mapOf("🤷" to listOf("boh", "mah"), "🤔" to listOf("boh", "mah")))
        fun pickFor(word: String, emoji: String) {
            openField()
            type(word)
            pick(emoji)
            shows("$word $emoji |")
        }
        fun offered(before: String): List<String> {
            openField("$before |")
            return bar.emoji
        }
        pickFor("boh", "🤔")
        assertEquals(listOf("🤔", "🤷"), offered("boh"))
        assertEquals("each word has its own", listOf("🤷", "🤔"), offered("mah"))
        pickFor("boh", "🤷")
        assertEquals("as often: the user's order", listOf("🤷", "🤔"), offered("boh"))
        repeat(2) { pickFor("boh", "🤔") }
        assertEquals(listOf("🤔", "🤷"), offered("boh"))
        Incognito.ON.set(context, true)
        repeat(9) { pickFor("boh", "🤷") }
        Incognito.ON.set(context, false)
        assertEquals("nothing is learned", listOf("🤔", "🤷"), offered("boh"))
        EmojiSettings.EMOJI_PICKED_FIRST.set(context, false)
        assertEquals(listOf("🤷", "🤔"), offered("boh"))
        EmojiSettings.EMOJI_PICKED_FIRST.set(context, true)
        assertEquals("forgotten", listOf("🤷", "🤔"), offered("boh"))
    }

    /** The host has no assets to read them from: every emoji is then without tones. */
    private fun withoutEmojiFiles() =
        EmojiData::class.java.getDeclaredField("loaded").apply { isAccessible = true }.set(null, emptyList<EmojiData.Category>())

    @Test
    fun aSumGetsItsResultInTheBar() {
        type("pay 12.50*3")
        assertEquals(listOf("37.50", "=37.50"), bar.shown)
        assertFalse(bar.replaces)
        pick("37.50")
        shows("pay 37.50|")
        type("+2")
        pick("=39.50")
        shows("pay 37.50+2=39.50|")
        assertEquals(emptyList<String>(), bar.shown)
        type(" 2*3 =")
        assertEquals(listOf("6"), bar.shown)
        pick("6")
        shows("pay 37.50+2=39.50 2*3 = 6|")
    }

    @Test
    fun deletingBackIntoASumWorksItOutAgain() {
        openField("(2+30|)")
        backspace()
        assertEquals(listOf("5", "=5"), bar.shown)
        type(")")
        assertEquals(listOf("5", "=5"), bar.shown)
        pick("5")
        shows("5|)")
    }

    @Test
    fun spaceNeverWritesAResult() {
        type("2+3 ")
        shows("2+3 |")
        set("sums", false)
        type("2+3")
        assertEquals(emptyList<String>(), bar.shown)
    }

    @Test
    fun aMeasureIsWrittenInOnesOwnUnitsOnlyIfPicked() {
        type("150 lbs")
        assertEquals("68 kg", bar.shown.last())
        type(" ")
        shows("150 lbs |")
        openField("150 lbs|")
        pick("68 kg")
        shows("68 kg|")
        openField("150 lb|s")
        assertFalse("68 kg" in bar.shown)
        AnswerSettings.CONVERSIONS.set(context, AnswerSettings.CONVERT_BOTH_WAYS)
        openField()
        type("10 m2")
        pick("108 sq ft")
        shows("108 sq ft|")
        AnswerSettings.CONVERSIONS.set(context, AnswerSettings.CONVERT_NOTHING)
        openField("150 lbs|")
        assertFalse("68 kg" in bar.shown)
    }

    @Test
    fun spaceWritesTheCorrectionTheBarAnnounced() {
        type("teh")
        assertEquals(listOf("the", "teh", "tea"), bar.shown)
        assertTrue(bar.replaces)
        type(" ")
        shows("the |")
        assertEquals(setOf("the"), learned())
        assertEquals(1, uses("the"))
    }

    @Test
    fun punctuationEndsAndCorrectsAWordToo() {
        type("teh,")
        shows("the,|")
    }

    @Test
    fun enterCorrectsTheWordBeforeANewLine() {
        type("teh")
        enter()
        assertEquals("the", text.toString().filter(Char::isLetter))
        assertEquals(setOf("the"), learned())
    }

    @Test
    fun enterSendsTheWordAsWrittenAndLearnsItIfItIsNoSlip() {
        engine.action = 4
        type("teh")
        enter()
        shows("teh|")
        assertEquals(emptySet<String>(), learned())
        openField()
        type("hello")
        enter()
        assertEquals(setOf("hello"), learned())
        PersonalWords.addOrUpdate(context, "on my way", rawShortcut = "omw")
        openField()
        type("omw")
        enter()
        shows("omw|")
        assertFalse("omw" in learned())
    }

    private fun mark(more: Int) = writer.onKey(KrustBridge.ACTION_MARK_WORDS, more)
    private fun endMark(delete: Boolean) = writer.onKey(KrustBridge.ACTION_END_MARK, if (delete) 1 else 0)

    @Test
    fun wordsMarkedGoOnlyWhenTheFingerLifts() {
        openField("one two, three |end")
        assertTrue(mark(1))
        shows("one two, [three ]end")
        assertTrue(writer.isMarking)
        assertTrue(mark(2))
        shows("one [two, three ]end")
        assertTrue(mark(-1))
        shows("one two[, three ]end")
        assertTrue(endMark(delete = true))
        shows("one two|end")
        assertFalse(writer.isMarking)
    }

    @Test
    fun wordsAreDeletedAtOnceWhereNoneCanBeMarked() {
        // Too long to count up to the cursor, in an app that does not say where it is.
        val long = "word ".repeat(500)
        openField("${long}one two three|")
        text.extracts = false
        assertTrue(mark(1))
        assertTrue(mark(1))
        shows("${long}one |")
        assertFalse(mark(-1))
        assertFalse(endMark(delete = true))
        shows("${long}one |")
    }

    @Test
    fun wordsMarkedCanAllBeSaved() {
        openField("one two|")
        assertTrue(mark(9))
        shows("[one two]")
        assertFalse("there are no more", mark(1))
        mark(-1)
        shows("one [two]")
        assertTrue(mark(-3))
        shows("one two|")
        assertFalse(endMark(delete = true))
        shows("one two|")
        mark(1)
        assertFalse("the touch was taken away", endMark(delete = false))
        shows("one two|")
    }

    @Test
    fun allTheWordsForAPlaceCanBeSeen() {
        val many = List(30) { "word${'a' + it % 26}${'a' + it / 26}" }
        engine.readings["wor"] = many
        type("wor")
        assertEquals(3, bar.shown.size)
        assertEquals(many.take(18), writer.moreSuggestions())
        pick(many[17])
        shows("${many[17]} |")

        engine.next[many[17]] = many
        assertEquals(many.take(18), writer.moreSuggestions())

        openField()
        bar.lastSwipe = listOf("home", "hole", "Holmes")
        glide("home", "hole")
        assertEquals(bar.lastSwipe, writer.moreSuggestions())
        pick("Holmes")
        shows("Holmes|")

        openField()
        glide("home", "hole", shift = KrustBridge.SHIFT_ONCE)
        assertEquals(listOf("Home", "Hole", "Holmes"), writer.moreSuggestions())
    }

    @Test
    fun moreWordsForACorrectionReadWhatWasTyped() {
        type("teh ")
        tapAt(3)
        assertEquals("teh", bar.original)
        assertEquals(listOf("tea", "ten"), writer.moreSuggestions())
        pick("ten")
        assertEquals("ten ", text.toString().replace("|", ""))
    }

    @Test
    fun aPickCanLeaveTheSpaceToTheUser() {
        set("space_after_pick", false)
        engine.readings["ten"] = listOf("then")
        type("teh")
        pick("ten")
        shows("ten|")
        assertFalse("picked, it stays as it is", bar.replaces)
        type(" ")
        shows("ten |")
        assertEquals("written once", listOf(1, 0, 1, 0, 0), counted())
        type("teh")
        pick("\uD83D\uDE42")
        shows("ten teh \uD83D\uDE42|")
        openField("teh| cat")
        pick("the")
        shows("the| cat")
    }

    @Test
    fun aWordPickedWithoutItsSpaceIsCorrectedOnceItGoesOn() {
        set("space_after_pick", false)
        engine.readings["tenn"] = listOf("then")
        type("teh")
        pick("ten")
        type("n ")
        shows("then |")
    }

    @Test
    fun aSwipeCanGoOnWithTheWordThere() {
        set("space_around_glide", false)
        type("teh")
        glide("home")
        shows("tehhome|")
        glide("work")
        shows("tehhomework|")
        type("s,")
        shows("tehhomeworks,|")
        glide("so")
        shows("tehhomeworks,so|")
    }

    @Test
    fun aNewLineCanBeStartedWhereEnterSends() {
        engine.action = 4
        type("- teh")
        edit { writer.startLine() }
        shows("- the\n- |")
        assertEquals(emptyList<Int>(), text.actions)
        enter()
        assertEquals(listOf(4), text.actions)
    }

    @Test
    fun aNewLineIsStillEnterWhereThereAreNoLines() {
        engine.action = 3
        type("teh")
        edit { writer.startLine() }
        shows("teh|")
        assertEquals("the search starts", listOf(3), text.actions)
    }

    @Test
    fun aNewLineInAPageIsPressedWithShift() {
        openField(field = WritingField(isWebPage = true))
        edit { writer.startLine() }
        shows("|")
        assertEquals("a chat there sends with Enter alone", 2, text.keysSent)
    }

    @Test
    fun enterLearnsNothingFromAUserNameOrInIncognito() {
        engine.action = 4
        for (field in listOf(WritingField(autoCorrectAllowed = false), WritingField(learningAllowed = false))) {
            openField(field = field)
            type("teh")
            enter()
            shows("teh|")
        }
        assertEquals(emptySet<String>(), learned())
    }

    @Test
    fun aCorrectionUndoneBeforeEnterIsHeldAgainstItOnce() {
        engine.action = 4
        type("teh ")
        backspace()
        enter()
        assertTrue("teh" in learned())
        // A chat empties its field once a message is sent, without starting it over.
        text = FakeTextField().apply { extracts = true }
        type("teh ")
        shows("the |")
    }

    @Test
    fun enterLeavesASwipedWordAlone() {
        glide("teh")
        enter()
        assertEquals("teh", text.toString().filter(Char::isLetter))
    }

    @Test
    fun withCorrectionOffTheWordStaysButIsStillOffered() {
        set("auto_correct_enabled", false)
        type("teh")
        assertEquals("the", bar.shown.first())
        assertFalse(bar.replaces)
        type(" ")
        shows("teh |")
    }

    @Test
    fun withSuggestionsOffNothingIsShownOrCorrected() {
        set("suggestions_enabled", false)
        type("teh ")
        shows("teh |")
        assertEquals(emptyList<String>(), bar.shown)
    }

    @Test
    fun aPasswordIsWrittenAsTypedAndNotLearned() {
        openField(field = WritingField(learningAllowed = false, autoCorrectAllowed = false))
        type("teh ")
        shows("teh |")
        assertEquals(emptySet<String>(), learned())
    }

    @Test
    fun anIncognitoFieldIsCorrectedButNotLearnedFrom() {
        openField(field = WritingField(learningAllowed = false))
        type("teh ")
        shows("the |")
        assertEquals(emptySet<String>(), learned())
    }

    @Test
    fun incognitoLearnsNothingUntilItIsSwitchedOff() {
        Incognito.ON.set(context, true)
        openField(field = WritingField.of(InputType.TYPE_CLASS_TEXT, 0, Incognito.ON.get(context)))
        type("teh ")
        shows("the |")
        EmojiSettings.recordRecentEmoji(context, "\uD83C\uDF55")
        assertEquals(emptySet<String>(), learned())
        assertEquals(emptyList<String>(), EmojiSettings.getRecentEmoji(context))

        Incognito.ON.set(context, false)
        openField(field = WritingField.of(InputType.TYPE_CLASS_TEXT, 0, Incognito.ON.get(context)))
        type("teh ")
        assertEquals(setOf("the"), learned())
    }

    @Test
    fun onlyAWholePairBringsTheLettersBack() {
        type("(")
        shows("(|)")
        assertEquals(1, bar.timesBackToLetters)
        type(")")
        shows("()|")
        openField("|ciao")
        type("(")
        shows("(|ciao")
        type("<")
        assertEquals("a sign alone stays on its page", 1, bar.timesBackToLetters)
        openField()
        glide("ciao")
        type("(")
        shows("ciao(|)")
        assertEquals("after a swipe too", 2, bar.timesBackToLetters)
        set("pair_to_letters", false)
        type("[")
        assertEquals(2, bar.timesBackToLetters)
    }

    @Test
    fun aSwipeGoesRightAgainstAnOpeningQuote() {
        FakePreferences.edit().putString("auto_pairs", "\"").apply()
        type("\"")
        shows("\"|\"")
        glide("ciao")
        shows("\"ciao|\"")
        type("\"")
        glide("a")
        shows("\"ciao\" a|")
        openField()
        type("\"")
        glide("po'")
        type("\"")
        shows("\"po'\"|")
    }

    @Test
    fun wordsAlreadyInTheFieldMakeNoPairs() {
        openField("purple |")
        type("zebra runs e poi ")
        assertEquals(setOf("zebra", "runs", "poi"), learned())
        assertFalse(FakePreferences.all.values.any { "purple" in it.toString() })
        val pairs = FakePreferences.all.values.filterIsInstance<String>().joinToString()
        assertTrue(pairs, "zebra${SEP}runs" in pairs)
        assertTrue(pairs, "e${SEP}poi" in pairs)
    }

    @Test
    fun whatWasCopiedInIncognitoStaysOutAfterIt() {
        assertEquals(0L, Incognito.untilMs(context))
        set("incognito", true)
        assertEquals("the setting alone is enough", Long.MAX_VALUE, Incognito.untilMs(context))
        Incognito.ON.set(context, true)
        assertEquals(Long.MAX_VALUE, Incognito.untilMs(context))
        val copiedAt = System.currentTimeMillis()
        Incognito.ON.set(context, false)
        assertTrue(Incognito.untilMs(context) in copiedAt..System.currentTimeMillis())
    }

    @Test
    fun aWordInsideAnAddressIsLeftAlone() {
        type("www.teh")
        assertFalse(bar.replaces)
        type(" ")
        shows("www.teh |")
        type("mario@teh ")
        shows("www.teh mario@teh |")
        assertFalse("teh" in learned())
    }

    @Test
    fun theEnglishPronounIsCapitalizedInEnglishOnly() {
        type("i ")
        shows("I |")
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        openField()
        type("i ")
        shows("i |")
    }

    @Test
    fun theBarAnnouncesThePronounToo() {
        engine.readings["i"] = listOf("i", "in", "is")
        type("i")
        assertEquals(listOf("I", "in", "is"), bar.shown)
        assertTrue(bar.replaces)
    }

    @Test
    fun aWordInsideALongAddressIsLeftAloneAsTheBarSays() {
        val address = "kibo.rs/" + "a-".repeat(24) + "teh"
        openField("$address|")
        assertFalse(bar.replaces)
        type(" ")
        shows("$address |")
    }

    @Test
    fun aBarBuiltAnewAnnouncesTheCorrectionAgain() {
        type("teh")
        for (startOver in listOf(writer::resumeField, { writer.showField(sameField = true) })) {
            bar.updateSuggestions(emptyList())
            startOver()
            assertEquals("the", bar.shown.firstOrNull())
            assertTrue(bar.replaces)
        }
    }

    @Test
    fun theSameWordInAnotherFieldIsReadAnew() {
        type("teh")
        openField("teh|", WritingField(autoCorrectAllowed = false))
        assertFalse(bar.replaces)
        type(" ")
        shows("teh |")
    }

    @Test
    fun aCorrectionIsNotCorrectedAgainWhileItsOriginalIsOffered() {
        engine.readings["the"] = listOf("they", "the")
        type("teh cat ")
        tapAt(3)
        assertEquals("teh", bar.original)
        type(" ")
        shows("the | cat ")
    }

    @Test
    fun aCorrectionUndoneIsNotMadeOnTheSameWordTypedOn() {
        engine.readings["tehh"] = listOf("the", "teeth")
        type("teh ")
        backspace()
        type("h")
        assertEquals("the", bar.shown.first())
        assertFalse(bar.replaces)
        type(" ")
        shows("tehh |")
    }

    @Test
    fun aWordDeletedIsNotWrittenBackCorrected() {
        type("i")
        backspace()
        type(" ")
        shows(" |")
        openField()
        type("teh")
        deleteWord()
        type(" ")
        shows(" |")
        openField()
        type("teh")
        tapAt(0)
        type(",")
        shows(",|teh")
    }

    @Test
    fun aSwipeThatReadsNoWordLeavesTheOneBeforeInTheBar() {
        type("teh")
        glide()
        assertEquals("the", bar.shown.firstOrNull())
        assertTrue(bar.replaces)
    }

    @Test
    fun theOriginalPutBackFromTheBarStays() {
        type("teh, ")
        tapAt(3)
        edit { writer.revertCorrection() }
        shows("teh|, ")
        assertFalse(bar.replaces)
        type(" ")
        shows("teh |, ")
    }

    @Test
    fun aCorrectedWordIsDeletedWithOneOfItsSpaces() {
        type("one teh two ")
        tapAt(5)
        edit { writer.deleteCorrection() }
        shows("one| two ")
        openField()
        type("teh two ")
        tapAt(1)
        edit { writer.deleteCorrection() }
        shows("|two ")
        openField()
        type("one teh.")
        tapAt(5)
        edit { writer.deleteCorrection() }
        shows("one|.")
    }

    @Test
    fun theSpaceBeforeADeletedLastWordStays() {
        type("one teh x")
        backspace()
        backspace()
        edit { writer.deleteCorrection() }
        shows("one |")
    }

    @Test
    fun anOriginalAddedToTheDictionaryIsBackAndNeverCorrectedAgain() {
        type("one teh two ")
        tapAt(5)
        edit { writer.keepOriginal() }
        shows("one teh |two ")
        assertEquals(listOf("teh"), engine.personal)
        assertEquals(listOf("teh"), PersonalWords.list(context).map { it.word })
    }

    @Test
    fun onlyASingleWordNoDictionaryHasCanBeAdded() {
        engine.dictionary += "house"
        type("my ho")
        assertTrue(writer.canAddToDictionary("Krustino"))
        assertTrue(writer.canAddToDictionary("l'Krustino"))
        assertFalse(writer.canAddToDictionary("House"))
        assertFalse(writer.canAddToDictionary("l'house"))
        assertFalse(writer.canAddToDictionary("a lot"))
        assertFalse(writer.canAddToDictionary("🏠"))
    }

    @Test
    fun aSuggestionIsAddedAsTheUserSpellsIt() {
        fun words() = PersonalWords.list(context).map { it.word }
        type("Krustino")
        assertEquals("krustino", writer.addToDictionary("Krustino"))
        assertEquals(listOf("krustino"), words())
        writer.undoAdding("krustino")
        assertEquals(emptyList<String>(), words())

        type(" my Iannox")
        assertEquals("Iannox", writer.addToDictionary("Iannox"))
        assertEquals("Kibo", writer.addToDictionary("l'Kibo"))
        assertEquals(listOf("Kibo", "Iannox"), words())
        assertEquals(listOf("krustino", "Iannox", "Kibo"), engine.personal)
    }

    @Test
    fun aRemovedSuggestionAddedToTheDictionaryIsBack() {
        type("krustino")
        writer.removeSuggestion("krustino")
        assertTrue(LearnedVocabulary.isRemoved(context, "krustino"))
        writer.addToDictionary("krustino")
        assertFalse(LearnedVocabulary.isRemoved(context, "krustino"))
    }

    @Test
    fun aCorrectionLeftAloneIsOfferedAgain() {
        type("one teh two ")
        tapAt(5)
        writer.leaveCorrection()
        assertNull(bar.original)
        tapAt(1)
        tapAt(5)
        assertEquals("teh", bar.original)
    }

    @Test
    fun aWordPickedWithTheCursorInsideOneReplacesAllOfIt() {
        openField("my ho|use")
        pick("home")
        shows("my home |")
        openField("my ho|use, here")
        pick("home")
        shows("my home|, here")
        openField("I do|n't know")
        pick("did")
        shows("I did |know")
        openField("del|l'amico")
        pick("della")
        shows("della |amico")
    }

    @Test
    fun aWordPickedAsItIsBeforeTheCursorPartsFromTheRest() {
        openField("the|house")
        pick("the")
        shows("the |house")
    }

    @Test
    fun aWordPickedBeforeASpaceTakesItForItsOwn() {
        openField("teh| house")
        pick("the")
        shows("the |house")
        type("big ")
        shows("the big |house")
        openField("my | house")
        pick("old")
        shows("my old |house")
        openField("teh|\nnext")
        pick("the")
        shows("the |\nnext")
    }

    @Test
    fun aWordPickedAsTypedIsNotCorrectedByTheNextSpace() {
        openField("teh| house")
        pick("teh")
        type(" ")
        shows("teh |house")
    }

    @Test
    fun anEmojiPickedInsideAWordFollowsAllOfIt() {
        openField("cat|s here")
        pick("\uD83D\uDC31")
        shows("cats \uD83D\uDC31 |here")
    }

    @Test
    fun theSameLettersAfterAnotherWordAreReadAnew() {
        engine.readings["non e"] = listOf("è", "e")
        openField("pane e non e|")
        assertTrue(bar.replaces)
        tapAt(6)
        assertFalse(bar.replaces)
        type(" ")
        shows("pane e | non e")
    }

    @Test
    fun aLetterThatLacksItsAccentGetsIt() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        engine.readings["e"] = listOf("è", "e")
        openField("non |")
        type("e")
        assertTrue(bar.replaces)
        type(" ")
        shows("non è |")
    }

    @Test
    fun theWordAfterItGivesAnEItsAccent() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        openField("lei e |")
        type("stata")
        assertEquals(listOf("è stata", "stata"), bar.shown)
        assertTrue(bar.replaces)
        type(" ")
        shows("lei è stata |")
        backspace()
        shows("lei e stata|")
        assertFalse(bar.replaces)
        type(" ")
        shows("lei e stata |")

        openField("lei e |")
        type("stata")
        pick("è stata")
        shows("lei è stata |")
        openField("lei e |")
        type("stata")
        pick("stata")
        shows("lei e stata |")

        engine.readings["statp"] = listOf("stato", "stati")
        openField("|")
        type("E statp,")
        shows("È stato,|")
        tapAt(4)
        assertEquals("E statp", bar.original)
        assertEquals(emptyList<String>(), bar.others)
        edit { writer.revertCorrection() }
        shows("E statp|,")
    }

    @Test
    fun aTypoUndoneTogetherWithTheAccentStays() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        engine.readings["statp"] = listOf("stato", "stati")
        openField("lei e |")
        type("statp ")
        shows("lei è stato |")
        backspace()
        assertFalse(bar.replaces)
        type(" ")
        shows("lei e statp |")

        openField("lei e |")
        type("statp, ")
        tapAt(9)
        edit { writer.revertCorrection() }
        shows("lei e statp|, ")
        assertFalse(bar.replaces)
    }

    @Test
    fun anEOnceKeptIsLeftAloneInTheField() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        engine.readings["non e"] = listOf("è", "e")
        openField("non |")
        type("e ")
        shows("non è |")
        backspace()
        type(" stato ")
        shows("non e stato |")

        for (keep in listOf({ type(" "); backspace(); type(" ") }, { pick("stata") })) {
            openField("lei e |")
            type("stata")
            keep()
            shows("lei e stata |")
            backspace()
            type(",")
            shows("lei e stata,|")
        }
        openField("lei e |")
        type("stata ")
        shows("lei è stata |")
    }

    @Test
    fun anAccentRemovedFromTheBarIsNotOfferedAgain() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        openField("lei e |")
        type("stata")
        writer.removeSuggestion("è stata")
        assertFalse(bar.replaces)
        writer.undoRemoving("è stata")
        assertTrue(bar.replaces)
    }

    @Test
    fun anEKeepsAsItIsWhereItMayJoinTwoWords() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        for (text in listOf("nata e morta", "lei e il", "pane e sempre", "questo e molto", "me stata")) {
            openField()
            type("$text ")
            shows("$text |")
        }
        FakePreferences.edit().putString("active_language_code", "EN").apply()
        openField()
        type("e stata ")
        shows("e stata |")
    }

    @Test
    fun whatComesAfterGivesOtherWordsTheirAccent() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        for ((typed, meant) in listOf(
            "Si grazie " to "Sì grazie ", "ma si dai " to "ma sì dai ", "sono la fuori " to "sono là fuori ",
            "resta li con " to "resta lì con ", "non ho fame ne la " to "non ho fame né la ",
            "Si, " to "Sì, ", "SI! " to "SÌ! ", "chi va la?" to "chi va là?", "è li." to "è lì.",
            "dove e?" to "dove è?",
        )) {
            openField()
            type(typed)
            shows("$meant|")
        }
        for (typed in listOf(
            "si vede ", "si è ", "la casa ", "li vedo ", "me ne da ", "ce ne in ", "la, la, ", "si ", "la ", "ne, ",
            "e? ", "tu e. "
        )) {
            openField()
            type(typed)
            shows("$typed|")
        }
    }

    @Test
    fun anAccentGivenByAMarkIsTakenBackForTheField() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        openField("è |")
        type("li.")
        shows("è lì.|")
        backspace()
        shows("è li|")
        type(". resta li, ")
        shows("è li. resta li, |")
        openField("è |")
        type("li, ")
        shows("è lì, |")
    }

    @Test
    fun wordsOfOtherLanguagesGetNoItalianAccent() {
        FakePreferences.edit().putString("active_language_code", "ES").apply()
        openField()
        type("si la ")
        shows("si la |")
    }

    @Test
    fun noOtherLetterOnItsOwnIsCorrected() {
        engine.readings["s"] = listOf("a", "s")
        type("s")
        assertFalse(bar.replaces)
        type(" ")
        shows("s |")
    }

    @Test
    fun aDayIsPutInPlaceOfWhatTellsIt() {
        val date = Dates.endOf("in 3 weeks", LocalDate.now(), listOf("EN"), monthFirst = Locale.getDefault().country == "US")!!
        openField("see you in 3 week|")
        type("s")
        pick(date.result)
        assertEquals("see you ${date.result}|", text.toString())
        openField("see you in 3 week|")
        type("s")
        pick(date.equation!!.trim())
        assertEquals("see you in 3 weeks${date.equation}|", text.toString())
        set("dates", false)
        openField("see you in 3 week|")
        type("s")
        assertFalse(date.result in bar.shown)
    }

    /** Enter, and the new line the app starts for it. */
    private fun newLine() {
        enter()
        edit { text.commitText("\n", 1) }
    }

    @Test
    fun aListGoesOnAtEnter() {
        openField("1. milk|")
        newLine()
        shows("1. milk\n2. |")
        backspace()
        shows("1. milk\n|")
        openField("- milk\n- |")
        enter()
        shows("- milk\n|")
        openField("- milk|")
        engine.action = 4
        enter()
        shows("- milk|")
    }

    @Test
    fun listsAreUpToTheUser() {
        FakePreferences.edit().putInt("lists", WritingSettings.LISTS_BULLETS).apply()
        openField("1. milk|")
        newLine()
        shows("1. milk\n|")
        openField("- milk|")
        newLine()
        shows("- milk\n- |")
        FakePreferences.edit().putInt("lists", WritingSettings.LISTS_NEVER).apply()
        openField("- milk|")
        newLine()
        shows("- milk\n|")
    }

    @Test
    fun theClockIsOfferedForWhatIsWritten() {
        openField("back in 20 minute|")
        type("s")
        assertEquals(20 * 60, bar.reminder?.seconds)
        type(" to")
        assertNull(bar.reminder)
        FakePreferences.edit().putInt("alarms", AnswerSettings.ALARMS_NEVER).apply()
        openField("back in 20 minute|")
        type("s")
        assertNull(bar.reminder)
    }

    @Test
    fun aTimeElsewhereIsPutInPlaceOfItself() {
        // Not the time there wherever the test runs.
        val place = if (TimeZones.endOf("at 3:00 in Tokyo", ZonedDateTime.now(), listOf("EN"), is24Hour = false) == null) "Londo" to "n" else "Toky" to "o"
        val time = TimeZones.endOf("at 3:00 in ${place.first}${place.second}", ZonedDateTime.now(), listOf("EN"), is24Hour = false)!!
        openField("call me at 3:00 in ${place.first}|")
        type(place.second)
        pick(time.result)
        assertEquals("call me ${time.result}|", text.toString())
        set("time_zones", false)
        openField("call me at 3:00 in ${place.first}|")
        type(place.second)
        assertFalse(time.result in bar.shown)
    }

    @Test
    fun spaceAlwaysWritesWhatTheBarSays() {
        engine.readings += mapOf(
            "i" to listOf("i", "it"), "it" to listOf("it", "hit"), "hte" to listOf("the", "hate"),
            "tehh" to listOf("the", "teeth"), "et" to listOf("at", "get"), "the" to listOf("the", "they"),
            "eh" to listOf("he", "eh"), "tt" to emptyList(), "hi" to listOf("his", "hi"), "ti" to listOf("TI", "tip")
        )
        val random = Random(7)
        repeat(400) { round ->
            TrustStore.corrections.clear(context)
            LearnedWords.clear(context)
            openField()
            // A second Space ends the sentence, which the bar has no part in.
            set("double_space_period", false)
            val keys = StringBuilder()
            repeat(40) {
                when (random.nextInt(16)) {
                    in 0..6 -> "tehi"[random.nextInt(4)].let { keys.append(it); type(it.toString()) }
                    7 -> { keys.append('<'); backspace() }
                    8 -> { keys.append("<<"); deleteWord() }
                    9 -> { keys.append("~"); glide() }
                    10 -> { keys.append("^"); if (bar.original != null) edit { writer.revertCorrection() } }
                    11, 12 -> random.nextInt(cursor() + 1).let { keys.append("[$it]"); tapAt(it) }
                    else -> {
                        val end = if (random.nextInt(3) == 0) "," else " "
                        val before = text.toString().substringBefore('|')
                        val typed = TextScan.wordAtEnd(before)
                        val announced = bar.shown.firstOrNull().takeIf { bar.replaces && bar.original == null }
                        type(end)
                        keys.append(end)
                        val now = text.toString().substringBefore('|')
                        // A soft space may be confirmed, or give way to the comma: no word is touched then.
                        val untouched = announced == null && now.filter(Char::isLetter) == before.filter(Char::isLetter)
                        if (!untouched) assertEquals("round $round: $keys", before.removeSuffix(typed) + announced + end, now)
                    }
                }
            }
        }
    }

    @Test
    fun theSentenceIsFollowedOnceAWordAndOnlyAmongSeveralLanguages() {
        type("ho visto ")
        assertEquals(emptyList<String>(), engine.followed)
        FakePreferences.edit().putInt("languages_together", Languages.mask(setOf("IT", "EN"))).apply()
        openField()
        engine.followed.clear()
        type("ho un ")
        assertEquals(listOf("ho ", "ho un "), engine.followed)

        engine.followed.clear()
        set("suggestions_enabled", false)
        type("bel ")
        assertEquals("swipes need it too", listOf("ho un bel "), engine.followed)
    }

    @Test
    fun languagesWrittenTogetherShareShortcutsAndLeaveTheItalianArticle() {
        PersonalWords.merge(context, listOf(PersonalWord("", "per favore", setOf("IT"), "pf")))
        type("pf ")
        shows("pf |")
        FakePreferences.edit().putInt("languages_together", Languages.mask(setOf("IT", "EN"))).apply()
        openField()
        type("pf i ")
        shows("per favore i |")
    }

    @Test
    fun backspaceRightAfterACorrectionBringsBackTheTypedWordForGood() {
        type("teh ")
        backspace()
        shows("teh|")
        assertFalse(bar.replaces)
        assertEquals("what it taught goes too", 0, uses("the"))
        type(" ")
        shows("teh |")
        assertTrue("teh" in learned())
    }

    @Test
    fun aLaterBackspaceOnlyDeletes() {
        type("teh a")
        backspace()
        backspace()
        shows("the|")
    }

    @Test
    fun backspaceOnlyDeletesWhenUndoingIsTurnedOff() {
        set("undo_autocorrect_backspace", false)
        type("teh ")
        backspace()
        shows("the|")
    }

    @Test
    fun aNewFieldForgetsTheLastCorrection() {
        type("teh ")
        openField("the |")
        backspace()
        shows("the|")
    }

    @Test
    fun textGluedToThePunctuationTakesTheCorrectionBack() {
        type("teh.r")
        shows("teh.r|")
    }

    @Test
    fun aCorrectionUndoneTwiceIsNoLongerMade() {
        repeat(2) {
            type("teh ")
            backspace()
            type(" ")
        }
        assertEquals(LearnedVocabulary.Held("the"), bar.held)
        type("teh ")
        shows("teh teh teh |")
        bar.undoHeld()
        type("teh ")
        shows("teh teh teh the |")
    }

    @Test
    fun theCursorBackOnACorrectionOffersTheOriginal() {
        type("teh cat ")
        tapAt(2)
        assertEquals("teh", bar.original)
        assertEquals(listOf("tea", "ten"), bar.others)
        edit { writer.revertCorrection() }
        shows("teh |cat ")
        assertNull(bar.original)
    }

    @Test
    fun aFieldThatDoesNotTellItsCursorOffersTheOriginalToo() {
        text.extracts = false
        type("teh cat ")
        tapAt(2)
        assertEquals("teh", bar.original)
        edit { writer.revertCorrection() }
        shows("teh |cat ")
    }

    @Test
    fun anotherReadingCanTakeTheCorrectionsPlace() {
        type("teh cat ")
        tapAt(2)
        pick("ten")
        shows("ten |cat ")
        assertTrue("ten" in learned())
        assertFalse("the" in learned())
    }

    @Test
    fun aPickedWordReplacesTheTypedOneAndItsSpaceIsSoft() {
        type("te")
        pick("tea")
        shows("tea |")
        type(",")
        shows("tea, |")
        type(" ")
        shows("tea, |")
    }

    @Test
    fun aPickAfterASpaceAddsAWord() {
        engine.next["good"] = listOf("morning")
        type("good ")
        assertEquals(listOf("morning"), bar.shown)
        assertFalse(bar.replaces)
        pick("morning")
        shows("good morning |")
    }

    @Test
    fun aPasswordIsWrittenAsTheKeysSayAndNeverShown() {
        PersonalWords.merge(context, listOf(PersonalWord("", "on my way", Languages.ALL, "omw")))
        for ((typed, written) in listOf("a(b" to "a(b|", "ab  c" to "ab  c|", "ab !" to "ab !|", "omw." to "omw.|", "teh " to "teh |")) {
            openField(field = WritingField(kind = FieldKind.PASSWORD))
            type(typed)
            assertEquals(written, text.toString())
            assertTrue(bar.shown.isEmpty())
        }
    }

    @Test
    fun nextWordsFollowShiftAndStayOutOfAddressesNumbersAndIncognito() {
        engine.next[""] = listOf("hello")
        engine.shift = KrustBridge.SHIFT_OFF + 1
        openField()
        assertEquals(listOf("Hello"), bar.shown)
        openField(field = WritingField(kind = FieldKind.URL))
        assertEquals(emptyList<String>(), bar.shown)
        openField(field = WritingField(isNumeric = true))
        assertEquals(emptyList<String>(), bar.shown)
        openField(field = WritingField(learningAllowed = false))
        assertEquals(emptyList<String>(), bar.shown)
    }

    @Test
    fun theWordsEveryoneWritesNextAreOnlyOfferedIfWantedAndNotInAnEmptyField() {
        engine.next["good"] = listOf("morning")
        engine.everyones["good"] = listOf("night")
        engine.everyones[""] = listOf("the")
        openField()
        assertEquals(emptyList<String>(), bar.shown)
        type("good ")
        assertEquals(listOf("morning", "night"), bar.shown)
        SuggestionSettings.NEXT_WORDS.set(context, SuggestionSettings.NEXT_WORDS_OWN)
        type("good ")
        assertEquals(listOf("morning"), bar.shown)
        SuggestionSettings.NEXT_WORDS.set(context, SuggestionSettings.NEXT_WORDS_NEVER)
        type("good ")
        assertEquals(emptyList<String>(), bar.shown)
    }

    @Test
    fun aQuickSecondSpaceEndsTheSentence() {
        type("cat  ")
        shows("cat. |")
    }

    @Test
    fun aShortcutIsWrittenOutBySpaceAndByItsSuggestion() {
        PersonalWords.addOrUpdate(context, "on my way", rawShortcut = "omw")
        type("omw")
        assertEquals(listOf("on my way", "omw"), bar.shown)
        type(" ")
        shows("on my way |")
        type("omw")
        pick("on my way")
        shows("on my way on my way |")
    }

    @Test
    fun aSwipedWordGetsItsSpaceFromWhatFollows() {
        glide("hello", "hells")
        shows("hello|")
        assertEquals(listOf("hello", "hells"), bar.shown)
        glide("world")
        shows("hello world|")
        type("a")
        shows("hello world a|")
        glide("cat")
        type(".")
        shows("hello world a cat.|")
    }

    @Test
    fun aSwipeFollowsShift() {
        glide("hello", shift = KrustBridge.SHIFT_CAPS)
        shows("HELLO|")
        openField()
        glide("hello", shift = KrustBridge.SHIFT_OFF + 1)
        shows("Hello|")
    }

    @Test
    fun backspaceTakesASwipedWordWholeAndWhatItTaught() {
        type("good ")
        glide("hello")
        assertEquals(1, uses("hello"))
        backspace()
        shows("good |")
        assertEquals(0, uses("hello"))
        assertFalse("hello" in learned())
    }

    @Test
    fun aPickSwapsTheSwipedWord() {
        glide("hello", "hells")
        pick("hells")
        shows("hells|")
        assertEquals(setOf("hells"), learned())
    }

    @Test
    fun aSwipeTheUserKeepsReplacingWritesTheOtherWord() {
        repeat(2) {
            glide("hello", "hells")
            pick("hells")
            type(" ")
        }
        assertEquals(LearnedVocabulary.Held("hello", "hells"), bar.held)
        glide("hello", "hells")
        shows("hells hells hells|")
    }

    @Test
    fun aSwipeDrawnAgainReadsAsTheNextWord() {
        type("say ")
        glide("hello", "hells", "hallo")
        backspace()
        glide("hello", "hells", "hallo")
        shows("say hells|")
        assertEquals("the first is still at hand", listOf("hells", "hallo", "hello"), bar.shown)
        backspace()
        glide("hello", "hells", "hallo")
        shows("say hallo|")
        backspace()
        glide("hello", "hells", "hallo")
        shows("say hello|")
        backspace()
        glide("cat", "car")
        shows("say cat|")
    }

    @Test
    fun aSwipeElsewhereOrAfterAnotherWordIsNoSecondTry() {
        glide("hello", "hells")
        backspace()
        type("oh ")
        glide("hello", "hells")
        shows("oh hello|")
        backspace()
        type("my ")
        glide("hello", "hells")
        shows("oh my hello|")
        backspace()
        set("swipe_again", false)
        glide("hello", "hells")
        shows("oh my hello|")
    }

    @Test
    fun aSwipeDrawnAgainShowsItsWordWhileTheFingerMoves() {
        type("say ")
        glide("hello", "hells")
        backspace()
        // The letter it starts on is typed until the finger moves.
        type("h")
        writer.onGlide(listOf("hello", "hells"), initialCharCommitted = true, shiftState = KrustBridge.SHIFT_OFF, isFinal = false)
        assertEquals(listOf("hells", "hello"), bar.shown)
        edit { writer.onGlide(listOf("hello", "hells"), initialCharCommitted = true, shiftState = KrustBridge.SHIFT_OFF, isFinal = true) }
        shows("say hells|")
    }

    @Test
    fun theNextSwipePutsTheOneBeforeRight() {
        engine.revised["hell world"] = "hello"
        glide("Hell", "hello")
        glide("world", "word")
        shows("Hello world|")
        assertEquals("the bar is still for the last swipe", listOf("world", "word"), bar.shown)
        tapAt(2)
        assertEquals("Hell", bar.original)
        writer.revertCorrection()
        shows("Hell |world")
    }

    @Test
    fun backspaceTakesASwipeAndWhatItChangedBeforeIt() {
        engine.revised["hell world"] = "hello"
        glide("oh")
        glide("hell", "hello")
        glide("world")
        shows("oh hello world|")
        backspace()
        shows("oh hell |")
        glide("no")
        shows("oh hell no|")
        backspace()
        shows("oh hell |")
    }

    @Test
    fun aTypedWordPutsTheSwipeBeforeItRight() {
        engine.revised["hell the"] = "hello"
        glide("hell", "hello")
        type(" teh ")
        shows("hello the |")
        backspace()
        shows("hell teh|")
        type(" ")
        shows("hell teh |")
    }

    @Test
    fun theBarOffersToUndoTheCorrectionJustMade() {
        type("teh ")
        assertEquals("teh", bar.undo)
        writer.undoLastCorrection()
        shows("teh |")
        assertEquals(null, bar.undo)
        assertTrue("kept on purpose, it is a word", "teh" in learned())
        type("cat ")
        shows("teh cat |")
    }

    @Test
    fun theOfferToUndoGoesWithTheNextKeyOrTheCursor() {
        type("teh ")
        type("c")
        assertEquals("typed on", null, bar.undo)
        writer.undoLastCorrection()
        shows("the c|")

        openField()
        type("teh ")
        tapAt(1)
        assertEquals("cursor moved", null, bar.undo)

        openField()
        type("teh ")
        pick("cat")
        assertEquals("a word picked", null, bar.undo)

        openField()
        type("teh ")
        backspace()
        assertEquals("undone already", null, bar.undo)
        shows("teh|")

        set("undo_in_bar", false)
        openField()
        type("teh ")
        assertEquals("turned off", null, bar.undo)
    }

    @Test
    fun theBarPutsBackASwipeRevisedByTheNextOne() {
        engine.revised["hell world"] = "hello"
        glide("hell", "hello")
        glide("world", "word")
        assertEquals("hell" to "world", bar.undo to bar.written)
        writer.undoLastCorrection()
        shows("hell world|")
        pick("word")
        shows("hell word|")
        backspace()
        shows("hell |")
    }

    @Test
    fun aSwipedWordTypedAgainIsTheUsers() {
        engine.revised["hell world"] = "hello"
        glide("hell", "hello")
        backspace()
        type("hell world ")
        shows("hell world |")

        openField()
        glide("hell", "hello")
        type(" wr")
        backspace()
        type("orld ")
        shows("hello world |")

        openField()
        type("shell ")
        glide("hell", "hello")
        backspace()
        type("he")
        pick("hell")
        type("world ")
        shows("shell hell world |")
    }

    @Test
    fun aSwipeTakenBackWithWhatItRevisedMayBeDrawnAgain() {
        engine.revised["hell world"] = "hello"
        glide("hell", "hello")
        glide("world", "word")
        backspace()
        glide("world", "word")
        shows("hell world|")
    }

    @Test
    fun aRevisedSwipeCountsAsOneCorrection() {
        engine.revised["hell world"] = "hello"
        glide("hell", "hello")
        glide("world")
        assertEquals("swiped", listOf(2, 2, 0, 1, 0), counted())
        openField()
        glide("hell", "hello")
        type(" world ")
        assertEquals("typed", listOf(4, 3, 0, 2, 0), counted())
        assertFalse("a guess teaches nothing", "hell" in learned() || "hello" in learned())
    }

    @Test
    fun aSwipeStaysOnceTheUserHadASayInIt() {
        engine.revised["hell world"] = "hello"
        glide("hello", "hell")
        pick("hell")
        glide("world")
        shows("hell world|")

        openField()
        glide("hello", "hell")
        backspace()
        glide("hello", "hell")
        glide("world")
        shows("hell world|")

        openField()
        glide("hell", "hello")
        type(", ")
        glide("world")
        shows("hell, world|")

        set("revise_glide", false)
        openField()
        glide("hell", "hello")
        glide("world")
        shows("hell world|")
    }

    @Test
    fun tapsTeachOnceTheirWordIsSureToStay() {
        type("cat teh ")
        assertEquals("the last word may still be taken back", listOf("cat>cat"), engine.tapped)
        backspace()
        type(" dog. ")
        assertEquals("the correction was undone", listOf("cat>cat", "teh>teh"), engine.tapped)
        type("teh ")
        writer.startField(WritingField())
        assertEquals(listOf("cat>cat", "teh>teh", "dog>dog", "teh>the"), engine.tapped)
    }

    @Test
    fun tapsTeachNothingWhereNothingIsLearnedOrWhenTurnedOff() {
        openField(field = WritingField(learningAllowed = false))
        type("one two ")
        openField()
        set("tap_habits_learned", false)
        type("one two ")
        glide("cat")
        type(" ")
        assertEquals(emptyList<String>(), engine.tapped)
    }

    @Test
    fun aSwipeCorrectsTheWordTypedBeforeItUnlessTurnedOff() {
        type("teh")
        glide("cat")
        shows("the cat|")
        set("correct_before_glide", false)
        openField()
        type("teh")
        glide("cat")
        shows("teh cat|")
    }

    @Test
    fun wordsShownDuringASwipeNeverCorrectTheOneTypedBefore() {
        type("cat")
        writer.onGlide(listOf("world"), initialCharCommitted = false, shiftState = 0, isFinal = false)
        assertEquals(listOf("world"), bar.shown)
        glide("world")
        shows("cat world|")
    }

    @Test
    fun theLetterASwipeStartedOnLeavesWithIt() {
        type("good h")
        edit { writer.onGlide(listOf("hello"), initialCharCommitted = true, shiftState = 0, isFinal = true) }
        shows("good hello|")
    }

    @Test
    fun aToolEndsTheSwipedWord() {
        glide("hello")
        writer.interrupt()
        backspace()
        shows("hell|")
    }

    @Test
    fun aRemovedSuggestionStaysOutUntilUndoneOrPicked() {
        type("te")
        writer.removeSuggestion("tea")
        assertTrue(LearnedVocabulary.isRemoved(context, "tea"))
        writer.undoRemoving("tea")
        assertFalse(LearnedVocabulary.isRemoved(context, "tea"))
        writer.removeSuggestion("tea")
        pick("tea")
        assertFalse(LearnedVocabulary.isRemoved(context, "tea"))
    }

    @Test
    fun anEmojiFollowsTheWordItWasOfferedFor() {
        type("pizza")
        pick("🍕")
        shows("pizza 🍕 |")
        assertTrue("pizza" in learned())
    }

    @Test
    fun anEmojiForASwipedWordCountsTheWordOnce() {
        glide("pizza")
        val (words, asSwiped) = LearnedWords.words(context)["pizza"] to counted()
        pick("🍕")
        shows("pizza 🍕 |")
        assertEquals(words, LearnedWords.words(context)["pizza"])
        assertEquals(asSwiped, counted())
    }

    @Test
    fun anEmojiAskedForByNameTakesItsPlace() {
        openField(":pizza|")
        pick("🍕")
        shows(":pizza 🍕 |")

        // Only now: the names themselves come from the app's files.
        openField("cat :pi|e now")
        set("emoji_by_name", true)
        pick("🍕")
        shows("cat 🍕 |now")
        assertFalse("pie" in learned())
        assertEquals(listOf("pi" to "🍕"), EmojiSettings.getNamedEmoji(context))

        set("suggestions_enabled", false)
        openField("cat :pie|")
        type(":")
        shows("cat :pie:|")
    }

    @Test
    fun theEmojiPickedForANameIsRemembered() {
        fun name(asked: String, emoji: String) = EmojiSettings.recordNamedEmoji(context, asked, emoji)
        name("Cuo", "💙")
        name("gat", "🐈")
        name("cuo", "❤️")
        assertEquals("the latest first, one for each name", listOf("cuo" to "❤️", "gat" to "🐈"), EmojiSettings.getNamedEmoji(context))
        Incognito.ON.set(context, true)
        name("piz", "🍕")
        Incognito.ON.set(context, false)
        assertEquals(2, EmojiSettings.getNamedEmoji(context).size)
        EmojiSettings.EMOJI_NAMES_LEARNED.set(context, false)
        name("piz", "🍕")
        assertEquals("forgotten", emptyList<Pair<String, String>>(), EmojiSettings.getNamedEmoji(context))
    }

    @Test
    fun aSignThatIsALetterToUnicodeIsAnEmojiToo() {
        type("info")
        pick("ℹ️")
        shows("info ℹ️ |")
    }

    @Test
    fun deletingAWordKeepsTheOnesBefore() {
        type("good cat")
        edit { writer.onKey(KrustBridge.ACTION_DELETE_WORD, 0) }
        shows("good |")
    }

    @Test
    fun undoneTextIsNoLongerACorrection() {
        type("teh ")
        edit {
            text.deleteSurroundingText(4, 0)
            text.commitText("teh", 1)
        }
        writer.onHistoryEdit()
        assertEquals(emptyList<String>(), bar.shown)
        tapAt(2)
        assertNull(bar.original)
    }

    @Test
    fun undoingLaterTextKeepsTheCorrectionBeforeIt() {
        type("teh cat")
        edit {
            text.deleteSurroundingText(3, 0)
            writer.onHistoryEdit()
        }
        tapAt(2)
        assertEquals("teh", bar.original)
    }

    @Test
    fun theSameFieldOpenedAgainStillOffersTheOriginal() {
        type("teh cat ")
        text.setSelection(2, 2)
        writer.startField(WritingField())
        writer.showField(sameField = true)
        assertEquals("teh", bar.original)
        writer.startField(WritingField())
        writer.showField()
        assertNull("another field", bar.original)
    }

    @Test
    fun theSameTextOpenedAgainStillKnowsTheSwipedWord() {
        fun openAgain() {
            writer.startField(WritingField(), sameText = true)
            writer.showField(sameField = true)
        }
        glide("hello")
        openAgain()
        type("a")
        shows("hello a|")
        glide("people")
        openAgain()
        backspace()
        shows("hello a |")
        pick("hello")
        openAgain()
        type(",")
        shows("hello a hello, |")
    }

    @Test
    fun aSwipeAfterAnApostropheThatEndsTheWordStartsAnother() {
        FakePreferences.edit().putString("active_language_code", "IT").apply()
        engine.readings["perche'"] = listOf("perché")
        openField("un po'|")
        glide("di")
        shows("un po' di|")
        openField("un|")
        glide("po'")
        glide("di")
        shows("un po' di|")
        openField()
        type("perche'")
        glide("non")
        shows("perché non|")
        openField("dell'|")
        glide("acqua")
        shows("dell'acqua|")
        FakePreferences.edit().putString("active_language_code", "EN").apply()
        openField("we'|")
        glide("re")
        shows("we're|")
    }

    @Test
    fun aFieldStartedOverGoesOnWhereItWas() {
        glide("hello")
        writer.resumeField()
        type("teh")
        shows("hello teh|")
        writer.resumeField()
        type(" ")
        shows("hello the |")
        writer.resumeField()
        type(",")
        shows("hello the, |")
    }

    @Test
    fun shiftOffersTheWordAtTheCursorInItsCase() {
        type("ciao")
        assertTrue(shift(KrustBridge.SHIFT_ONCE))
        assertEquals("Ciao", bar.shown.first())
        assertFalse(bar.replaces)
        assertTrue(shift(KrustBridge.SHIFT_CAPS))
        assertEquals("CIAO", bar.shown.first())
        pick("CIAO")
        shows("CIAO|")
        assertEquals("caps lock stays", KrustBridge.SHIFT_CAPS, engine.shift)
        assertTrue(shift(KrustBridge.SHIFT_OFF))
        pick("ciao")
        shows("ciao|")
    }

    @Test
    fun aWordRecasedInTheTextKeepsTheCursorAndTheSpaces() {
        for ((before, after) in listOf("dico |ciao a te" to "dico |Ciao a te", "dico ci|ao a te" to "dico Ci|ao a te", "dico ciao|, a te" to "dico Ciao|, a te")) {
            openField(before)
            assertTrue(shift(KrustBridge.SHIFT_ONCE))
            pick("Ciao")
            shows(after)
            assertEquals("the capital is used up", KrustBridge.SHIFT_OFF, engine.shift)
        }
        assertEquals(emptySet<String>(), learned())
    }

    @Test
    fun shiftTurnedOffAgainBringsTheSuggestionsBack() {
        type("teh")
        val usual = bar.shown
        shift(KrustBridge.SHIFT_ONCE)
        assertEquals("what Space writes is still in sight", listOf("Teh", "the"), bar.shown)
        shift(KrustBridge.SHIFT_CAPS)
        assertFalse(shift(KrustBridge.SHIFT_OFF))
        assertEquals(usual, bar.shown)
        assertTrue(bar.replaces)
        shift(KrustBridge.SHIFT_ONCE)
        type(" ")
        shows("the |")
    }

    @Test
    fun shiftTurnedOffWhereACapitalWasDueOffersItAllTheSame() {
        openField("|ciao")
        assertTrue(shift(KrustBridge.SHIFT_OFF))
        assertEquals(listOf("Ciao"), bar.shown)
        assertFalse(shift(KrustBridge.SHIFT_OFF))
    }

    @Test
    fun aSwipedWordCanBeRecasedAndStillWaitsForItsSpace() {
        glide("ciao", "ciò")
        shift(KrustBridge.SHIFT_ONCE)
        assertEquals(listOf("Ciao"), bar.shown)
        shift(KrustBridge.SHIFT_CAPS)
        shift(KrustBridge.SHIFT_OFF)
        assertEquals(listOf("ciao", "ciò"), bar.shown)
        shift(KrustBridge.SHIFT_ONCE)
        pick("Ciao")
        shows("Ciao|")
        assertEquals("the others follow", listOf("Ciao", "Ciò"), bar.shown)
        pick("Ciò")
        shows("Ciò|")
        type("a")
        shows("Ciò a|")
        openField("dell'|")
        glide("acqua")
        shift(KrustBridge.SHIFT_CAPS)
        pick("DELL'ACQUA")
        shows("DELL'ACQUA|")
        backspace()
        shows("DELL'|")
    }

    @Test
    fun aCorrectedWordCanBeRecasedToo() {
        type("teh ")
        tapAt(2)
        assertEquals("teh", bar.original)
        assertTrue(shift(KrustBridge.SHIFT_CAPS))
        assertNull(bar.original)
        pick("THE")
        shows("TH|E ")
        openField()
        type("teh ")
        tapAt(2)
        shift(KrustBridge.SHIFT_ONCE)
        shift(KrustBridge.SHIFT_OFF)
        assertEquals("teh", bar.original)
    }

    @Test
    fun shiftOffersNothingAwayFromAWordInAPasswordOrOnceTurnedOff() {
        openField("ciao |")
        assertFalse(shift(KrustBridge.SHIFT_ONCE))
        openField("[12]")
        assertFalse(shift(KrustBridge.SHIFT_ONCE))
        openField("ciao|", WritingField(kind = FieldKind.PASSWORD))
        assertFalse(shift(KrustBridge.SHIFT_ONCE))
        set("shift_word_case", false)
        openField("ciao|")
        assertFalse(shift(KrustBridge.SHIFT_ONCE))
    }

    @Test
    fun aLetterAfterShiftGoesBackToTheUsualSuggestions() {
        type("c")
        shift(KrustBridge.SHIFT_ONCE)
        writer.onSelectionChanged(0, 0, 1, 1)
        assertEquals("told late of the letter before", "C", bar.shown.first())
        type("d")
        assertEquals(listOf("cd"), bar.shown)
    }
}
