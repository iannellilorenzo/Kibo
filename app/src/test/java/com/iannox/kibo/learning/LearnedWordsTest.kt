package com.iannox.kibo.learning

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.KiboImeService
import com.iannox.kibo.LearningEngine
import com.iannox.kibo.words.Languages
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class LearnedWordsTest {

    private lateinit var context: FakeContext
    private val engine = FakeEngine()

    /** Adds up what it is told, and learns the word after an apostrophe unless it [knows] the whole. */
    private class FakeEngine : LearningEngine {
        val words = HashMap<String, Int>()
        val pairs = HashMap<Pair<String, String>, Int>()
        val knows = HashSet<String>()

        override fun safeLearnableWord(word: String) = if (word in knows) word else word.substringAfterLast('\'')
        override fun safeLearnWord(word: String, boost: Int) = add(words, word, boost)
        override fun safeAddPersonalWord(word: String, langMask: Int) = Unit
        override fun safeIsInDictionary(word: String) = false
        override fun safeUnlearnWord(word: String, boost: Int) = add(words, word, -boost)
        override fun safeRecordWordHistory(prevWord: String, word: String, delta: Int) = add(pairs, prevWord to word, delta)
        override fun safeSetBlockedWords(words: Collection<String>) = Unit

        private fun <K> add(counts: HashMap<K, Int>, key: K, by: Int) {
            val sum = (counts[key] ?: 0) + by
            if (sum == 0) counts.remove(key) else counts[key] = sum
        }
    }

    @Before
    fun setUp() {
        context = FakeContext(File("unused"))
        // Parsed once per process: without this it would outlive the test that filled it.
        LearnedWords.clear(context)
        language("IT")
    }

    private fun language(code: String) = FakePreferences.edit().putString("active_language_code", code).apply()
    private fun record(word: String, boost: Int = TYPED) = LearnedWords.record(context, word, boost, engine)
    private fun unlearn(word: String, boost: Int) = LearnedWords.unlearn(context, word, boost, engine)
    private fun recordPair(prev: String, word: String, delta: Int = 1) =
        LearnedWords.recordPair(context, prev, word, delta, engine)

    private fun stored() = LearnedWords.words(context)

    /** What a reload of the dictionaries would give the engine. */
    private fun confirmed() = stored().filterValues { it.confirmed }.mapValues { it.value.freq }

    @Test
    fun aTypedWordReachesTheEngineTheSecondTime() {
        record("Zurbolo")
        assertEquals(setOf("zurbolo"), stored().keys)
        assertEquals(emptyMap<String, Int>(), engine.words)
        record("zurbolo")
        assertEquals(mapOf("zurbolo" to 560), engine.words)
        record("zurbolo")
        assertEquals(mapOf("zurbolo" to 640), engine.words)
    }

    @Test
    fun aWordPickedOnPurposeReachesTheEngineAtOnce() {
        record("zurbolo", PICKED)
        assertEquals(mapOf("zurbolo" to 650), engine.words)
    }

    @Test
    fun undoingTheOnlyUseOfAWordForgetsIt() {
        record("zurbolo", PICKED)
        unlearn("Zurbolo", PICKED)
        assertEquals(emptySet<String>(), stored().keys)
        assertEquals(emptyMap<String, Int>(), engine.words)
        unlearn("mai", PICKED)
        assertEquals(emptyMap<String, Int>(), engine.words)
    }

    @Test
    fun aWordUndoneBelowConfirmationStaysStoredButLeavesTheEngine() {
        repeat(2) { record("zurbolo") }
        unlearn("zurbolo", TYPED)
        assertEquals(480, stored()["zurbolo"]?.freq)
        assertEquals(emptyMap<String, Int>(), engine.words)
    }

    @Test
    fun theEngineAlwaysKnowsWhatAReloadWouldGiveIt() {
        val random = Random(7)
        val words = listOf("ciao", "sole", "mare", "luna")
        repeat(500) { step ->
            val word = words.random(random)
            val boost = listOf(TYPED, 150, 200, PICKED, 500).random(random)
            if (random.nextBoolean()) record(word, boost) else unlearn(word, boost)
            assertEquals("step $step", confirmed(), engine.words)
        }
    }

    @Test
    fun onlyWhatIsSpelledAsAWordIsLearned() {
        for (junk in listOf("c3po", "a", "", "po'", "...")) {
            record(junk, PICKED)
            recordPair("il", junk)
        }
        assertEquals(emptySet<String>(), stored().keys)
        assertEquals(emptyMap<String, Int>(), engine.words)
        assertEquals(emptyMap<Pair<String, String>, Int>(), engine.pairs)
    }

    @Test
    fun anElidedWordIsLearnedAsTheEngineReadsIt() {
        engine.knows += "l'ho"
        record("dell'acqua", PICKED)
        record("L'ho", PICKED)
        assertEquals(setOf("acqua", "l'ho"), stored().keys)
        unlearn("dell'acqua", PICKED)
        assertEquals(setOf("l'ho"), engine.words.keys)
    }

    @Test
    fun aWordBelongsToTheLanguagesItWasWrittenIn() {
        record("zurbolo")
        assertEquals(setOf("IT"), stored()["zurbolo"]?.languages)
        language("EN")
        record("zurbolo")
        assertEquals(setOf("IT", "EN"), stored()["zurbolo"]?.languages)
    }

    @Test
    fun aWordBelongsToAllTheLanguagesWrittenTogether() {
        FakePreferences.edit().putInt("languages_together", Languages.mask(setOf("IT", "EN"))).apply()
        record("zurbolo")
        assertEquals(setOf("IT", "EN"), stored()["zurbolo"]?.languages)
    }

    @Test
    fun theWordsLeftUnusedLongestMakeRoom() {
        val words = List(301) { i -> "parola" + ('a' + i / 26) + ('a' + i % 26) }
        words.take(300).forEach { record(it) }
        record(words[0])
        record(words[300])
        val kept = stored().keys
        assertEquals(300, kept.size)
        assertNull("the oldest not used since", stored()[words[1]])
        assertEquals(listOf(words[0], words[300]), kept.toList().takeLast(2))
    }

    @Test
    fun aPairIsCountedAndTakenBack() {
        recordPair("Il ", "Sole")
        recordPair("il", "sole")
        assertEquals(mapOf(("il" to "sole") to 2), engine.pairs)
        assertEquals("il\tsole\t2\t1\n", LearnedWords.historyTsv(context))
        repeat(2) { recordPair("il", "sole", -1) }
        assertEquals(emptyMap<Pair<String, String>, Int>(), engine.pairs)
        assertEquals("", LearnedWords.historyTsv(context))
    }

    @Test
    fun takingBackAPairReachesOneCountedBeforeLanguagesWere() {
        LearnedWords.mergeHistory(context, "il\u001Fsole\u001F2")
        recordPair("il", "sole", -1)
        assertEquals("il\tsole\t1\t31\n", LearnedWords.historyTsv(context))
        // Once counted in this language too, that is the one a rejection is about.
        recordPair("il", "sole")
        recordPair("il", "sole", -1)
        assertEquals("il\tsole\t1\t31\n", LearnedWords.historyTsv(context))
    }

    private companion object {
        // What KiboImeService gives a word typed and left as it is, and one picked from the bar.
        const val TYPED = 80
        const val PICKED = 250
    }
}
