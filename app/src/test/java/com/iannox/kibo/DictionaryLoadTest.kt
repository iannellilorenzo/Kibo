package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DictionaryLoadTest {

    @get:Rule
    val files = TemporaryFolder()

    private lateinit var context: FakeContext
    private val engine = FakeEngine()

    /** Forgets what it merged when a load begins, as krust does, and gives [answers] by text. */
    private class FakeEngine : DictionaryEngine {
        val merged = ArrayList<Pair<String, Int>>()
        val answers = HashMap<String, Int>()
        var loads = 0

        override fun safeBeginLoad() {
            loads++
            merged.clear()
        }

        override fun safeMergeDictionary(dictText: String, langMask: Int) = merge(dictText.trim(), langMask)
        override fun safeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int) =
            merge("binary " + String(dictBytes), langMask)

        private fun merge(text: String, langMask: Int): Int {
            val answer = answers[text] ?: 1
            if (answer >= 0) merged += text to langMask
            return answer
        }
    }

    @Before
    fun setUp() {
        context = FakeContext(files.root)
    }

    private fun load(): Set<String> =
        KiboDictionaryLoader.mergeDictionaries(context, engine) { asset -> asset.byteInputStream() }

    private fun import(words: String, languages: Set<String> = setOf("IT")): KiboPrefs.ImportedDictionary =
        KiboPrefs.importDictionaryBytes(context, words.toByteArray(), "$words.txt", languages)!!

    /** Stored as a file krust reads by itself: importing one needs krust to count its words. */
    private fun importBinary(content: String): KiboPrefs.ImportedDictionary {
        val text = import(content)
        val binary = text.copy(fileName = text.fileName.replace(".txt", ".dict"), wordCount = -1)
        val dir = KiboPrefs.getDictionariesDir(context)
        File(dir, text.fileName).delete()
        File(dir, binary.fileName).writeText(content)
        val prefs = KiboPrefs.prefs(context)
        val stored = prefs.getString("imported_dicts_v2", null)!!
        prefs.edit().putString("imported_dicts_v2", stored.replace(text.fileName, binary.fileName)).apply()
        return binary
    }

    private fun wordCount(dict: KiboPrefs.ImportedDictionary) =
        KiboPrefs.getImportedDictionaries(context).single { it.id == dict.id }.wordCount

    private val bundled = listOf("kibo_it.tsv" to 1, "kibo_en.tsv" to 2)

    @Test
    fun everyDictionaryIsMergedForItsLanguages() {
        import("ciao", setOf("IT", "ES"))
        import("hello", setOf("EN"))
        assertEquals(emptySet<String>(), load())
        assertEquals(bundled + listOf("ciao" to 5, "hello" to 2), engine.merged)
        assertEquals(1, engine.loads)
    }

    @Test
    fun dictionariesSwitchedOffAreNotMerged() {
        KiboPrefs.BASE_DICT_ENABLED.set(context, false)
        KiboPrefs.toggleImportedDictionary(context, import("ciao").id)
        import("hello")
        assertEquals(emptySet<String>(), load())
        assertEquals(listOf("hello" to 1), engine.merged)
    }

    @Test
    fun anUnreadableFileIsLeftOutAlone() {
        val broken = import("ciao")
        import("hello")
        // A folder exists but cannot be read as a file.
        File(KiboPrefs.getDictionariesDir(context), broken.fileName).run { delete(); mkdir() }
        assertEquals(setOf(broken.fileName), load())
        assertEquals(bundled + ("hello" to 1), engine.merged)
        assertEquals(1, engine.loads)
    }

    @Test
    fun aRefusedDictionaryIsLeftOutWithoutStartingOver() {
        val broken = import("ciao")
        import("hello")
        engine.answers["ciao"] = -1
        assertEquals(setOf(broken.fileName), load())
        assertEquals(bundled + ("hello" to 1), engine.merged)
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
        assertEquals(bundled + listOf("ciao" to 1, "hola" to 1), engine.merged)
        assertEquals(3, engine.loads)
    }

    @Test
    fun aBundledDictionaryThatLosesTheLoadIsLeftOutToo() {
        import("ciao")
        engine.answers["kibo_it.tsv"] = KrustBridge.LOAD_LOST
        assertEquals(setOf("kibo_it.tsv"), load())
        assertEquals(listOf("kibo_en.tsv" to 2, "ciao" to 1), engine.merged)
    }

    @Test
    fun binaryDictionariesKeepTheWordsTheEngineCounted() {
        val good = importBinary("good")
        val bad = importBinary("bad")
        engine.answers["binary good"] = 1200
        engine.answers["binary bad"] = -1
        assertEquals(setOf(bad.fileName), load())
        assertEquals(bundled + ("binary good" to 1), engine.merged)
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
        assertEquals(bundled + ("ciao" to 1), engine.merged)
    }

    @Test
    fun wordListsAreImportedWithoutBlankLinesAndComments() {
        val dict = import("# mine\r\n\r\nciao\r\n sole \r\n")
        assertEquals(2, dict.wordCount)
        assertEquals("ciao\nsole\n", File(KiboPrefs.getDictionariesDir(context), dict.fileName).readText())
        assertNull(KiboPrefs.importDictionaryBytes(context, "# only a comment".toByteArray(), "empty.txt", setOf("IT")))
    }

    @Test
    fun aDictionaryWhoseFileIsGoneIsForgotten() {
        val gone = import("ciao")
        val kept = import("hello")
        File(KiboPrefs.getDictionariesDir(context), gone.fileName).delete()
        assertEquals(emptySet<String>(), load())
        assertEquals(listOf(kept), KiboPrefs.getImportedDictionaries(context))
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
