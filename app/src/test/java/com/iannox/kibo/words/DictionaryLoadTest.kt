package com.iannox.kibo.words

import com.iannox.kibo.DictionaryEngine
import com.iannox.kibo.FakeContext
import com.iannox.kibo.KrustBridge
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DictionaryLoadTest {

    @get:Rule
    val files = TemporaryFolder()

    private lateinit var context: FakeContext
    private val engine = FakeEngine()

    /** Forgets what it merged when a load begins, as krust does, and gives [answers] by text. */
    private class FakeEngine : DictionaryEngine {
        val merged = ArrayList<Pair<String, Int>>()
        val pairs = ArrayList<Pair<String, Int>>()
        val nextWords = ArrayList<Pair<String, Int>>()
        val answers = HashMap<String, Int>()
        var loads = 0

        override fun safeBeginLoad() {
            loads++
            merged.clear()
            pairs.clear()
            nextWords.clear()
        }

        override fun safeMergeDictionary(dictText: String, langMask: Int) = merge(dictText.trim(), langMask)
        override fun safeMergeVocabulary(words: ByteArray, langMask: Int) = merge(String(words), langMask)
        override fun safeMergePairs(pairs: ByteArray, langMask: Int) = merge(String(pairs), langMask, this.pairs)
        override fun safeMergeNextWords(nextWords: ByteArray, langMask: Int) = merge(String(nextWords), langMask, this.nextWords)
        override fun safeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int) =
            merge("binary " + String(dictBytes), langMask)
        override fun safeCountBinaryDictionary(dictBytes: ByteArray) = answers["binary " + String(dictBytes)] ?: 1

        private fun merge(text: String, langMask: Int, into: MutableList<Pair<String, Int>> = merged): Int {
            val answer = answers[text] ?: 1
            if (answer >= 0) into += text to langMask
            return answer
        }
    }

    @Before
    fun setUp() {
        context = FakeContext(files.root)
    }

    private fun load(): Set<String> =
        KiboDictionaryLoader.mergeDictionaries(context, engine) { asset -> asset.byteInputStream() }

    private fun import(words: String, languages: Set<String> = setOf("IT")): ImportedDictionary =
        ImportedDictionaries.import(context, words.toByteArray(), "$words.txt", languages, engine)!!

    /** Not counted yet, as the ones imported before 0.11.0. */
    private fun importBinary(content: String): ImportedDictionary {
        val dict = ImportedDictionaries.import(context, content.toByteArray(), "$content.dict", setOf("IT"), engine)!!
        ImportedDictionaries.setWordCount(context, dict.id, -1)
        return dict
    }

    private fun wordCount(dict: ImportedDictionary) =
        ImportedDictionaries.list(context).single { it.id == dict.id }.wordCount

    private val bundled = listOf("kibo_it.tsv" to 1, "kibo_en.tsv" to 2)
    private val common = listOf("common_it.tsv" to 1, "common_en.tsv" to 2)

    @Test
    fun everyDictionaryIsMergedForItsLanguages() {
        import("ciao", setOf("IT", "ES"))
        import("hello", setOf("EN"))
        assertEquals(emptySet<String>(), load())
        assertEquals(bundled + listOf("ciao" to 5, "hello" to 2) + common, engine.merged)
        assertEquals(1, engine.loads)
    }

    @Test
    fun dictionariesSwitchedOffAreNotMerged() {
        LanguageSettings.BASE_DICT_ENABLED.set(context, false)
        ImportedDictionaries.toggle(context, import("ciao").id)
        import("hello")
        assertEquals(emptySet<String>(), load())
        assertEquals(listOf("hello" to 1), engine.merged)
    }

    @Test
    fun anUnreadableFileIsLeftOutAlone() {
        val broken = import("ciao")
        import("hello")
        // A folder exists but cannot be read as a file.
        File(ImportedDictionaries.dir(context), broken.fileName).run { delete(); mkdir() }
        assertEquals(setOf(broken.fileName), load())
        assertEquals(bundled + ("hello" to 1) + common, engine.merged)
        assertEquals(1, engine.loads)
    }

    @Test
    fun aRefusedDictionaryIsLeftOutWithoutStartingOver() {
        val broken = import("ciao")
        import("hello")
        engine.answers["ciao"] = -1
        assertEquals(setOf(broken.fileName), load())
        assertEquals(bundled + ("hello" to 1) + common, engine.merged)
        assertEquals(1, engine.loads)
    }

    @Test
    fun aDictionaryThatLosesTheLoadCostsNoOtherItsWords() {
        import("ciao")
        val first = import("hello")
        import("hola")
        val second = import("hallo")
        engine.answers["hello"] = KrustBridge.LOAD_LOST
        engine.answers["hallo"] = KrustBridge.LOAD_LOST
        assertEquals(setOf(first.fileName, second.fileName), load())
        assertEquals(bundled + listOf("ciao" to 1, "hola" to 1) + common, engine.merged)
        assertEquals(3, engine.loads)
    }

    @Test
    fun aBundledDictionaryThatLosesTheLoadIsLeftOutToo() {
        import("ciao")
        engine.answers["kibo_it.tsv"] = KrustBridge.LOAD_LOST
        assertEquals(setOf("kibo_it.tsv"), load())
        assertEquals(listOf("kibo_en.tsv" to 2, "ciao" to 1) + common, engine.merged)
    }

    @Test
    fun binaryDictionariesKeepTheWordsTheEngineCounted() {
        val good = importBinary("good")
        val bad = importBinary("bad")
        engine.answers["binary good"] = 1200
        engine.answers["binary bad"] = -1
        assertEquals(setOf(bad.fileName), load())
        assertEquals(bundled + ("binary good" to 1) + common, engine.merged)
        assertEquals(1200, wordCount(good))
        assertEquals(0, wordCount(bad))
    }

    @Test
    fun aRepairedDictionaryIsBackAtTheNextLoad() {
        val dict = import("ciao")
        engine.answers["ciao"] = KrustBridge.LOAD_LOST
        assertEquals(setOf(dict.fileName), load())
        engine.answers.clear()
        assertEquals(emptySet<String>(), load())
        assertEquals(bundled + ("ciao" to 1) + common, engine.merged)
    }

    @Test
    fun aFullDictionaryStandsInForTheCommonWordsOfItsLanguage() {
        val full = importBinary("full")
        engine.answers["binary full"] = 170_000
        assertEquals(emptySet<String>(), load())
        assertEquals(bundled + ("binary full" to 1) + ("common_en.tsv" to 2), engine.merged)

        ImportedDictionaries.toggle(context, full.id)
        load()
        assertEquals("off, it lists nothing", bundled + common, engine.merged)
    }

    @Test
    fun wordPairsComeWithTheBuiltInWordsWhateverIsImported() {
        val wordPairs = listOf("pairs_it.tsv" to 1, "pairs_en.tsv" to 2)
        importBinary("full")
        engine.answers["binary full"] = 170_000
        load()
        assertEquals(wordPairs, engine.pairs)
        assertEquals(listOf("next_it.tsv" to 1, "next_en.tsv" to 2), engine.nextWords)

        engine.answers["pairs_it.tsv"] = KrustBridge.LOAD_LOST
        assertEquals(setOf("pairs_it.tsv"), load())
        assertEquals(wordPairs.drop(1), engine.pairs)

        LanguageSettings.BASE_DICT_ENABLED.set(context, false)
        load()
        assertEquals(emptyList<Pair<String, Int>>(), engine.pairs)
        assertEquals(emptyList<Pair<String, Int>>(), engine.nextWords)
    }

    @Test
    fun aFullDictionaryThatBrokeLeavesTheCommonWords() {
        importBinary("full")
        engine.answers["binary full"] = KrustBridge.LOAD_LOST
        load()
        assertEquals(bundled + common, engine.merged)
    }

    @Test
    fun wordListsAreImportedWithoutBlankLinesAndComments() {
        val dict = import("# mine\r\n\r\nciao\r\n sole \r\n")
        assertEquals(2, dict.wordCount)
        assertEquals("ciao\nsole\n", File(ImportedDictionaries.dir(context), dict.fileName).readText())
        assertNull(ImportedDictionaries.import(context, "# only a comment".toByteArray(), "empty.txt", setOf("IT"), engine))
    }

    @Test
    fun aDictionaryWhoseFileIsGoneIsForgotten() {
        val gone = import("ciao")
        val kept = import("hello")
        File(ImportedDictionaries.dir(context), gone.fileName).delete()
        assertEquals(emptySet<String>(), load())
        assertEquals(listOf(kept), ImportedDictionaries.list(context))
    }

    @Test
    fun textFilesAreReadInTheirEncoding() {
        val bom = "\uFEFF"
        assertEquals("perché", KiboDictionaryLoader.decodeText("perché".toByteArray()))
        assertEquals("perché", KiboDictionaryLoader.decodeText((bom + "perché").toByteArray()))
        assertEquals("perché", KiboDictionaryLoader.decodeText((bom + "perché").toByteArray(Charsets.UTF_16LE)))
        assertEquals("perché", KiboDictionaryLoader.decodeText((bom + "perché").toByteArray(Charsets.UTF_16BE)))
    }
}
