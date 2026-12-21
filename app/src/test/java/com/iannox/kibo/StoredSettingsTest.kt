package com.iannox.kibo

import com.iannox.kibo.learning.LearnedWord
import com.iannox.kibo.learning.LearnedWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What is read back from storage, as earlier versions wrote it and through a backup. */
class StoredSettingsTest {

    @get:Rule
    val files = TemporaryFolder()

    private lateinit var context: FakeContext

    @Before
    fun setUp() {
        context = FakeContext(files.root)
        // Parsed once per process: without this it would outlive the test that filled it.
        LearnedWords.clear(context)
    }

    private fun stored(key: String) = FakePreferences.getString(key, null)

    private fun store(key: String, value: String) = FakePreferences.edit().putString(key, value).apply()

    private fun entry(vararg fields: String) = fields.joinToString("\u001F")

    private fun export(everything: Boolean) = SettingsBackup.export(context, everything, everything, everything)

    @Test
    fun aBackupBringsEverythingToAnotherPhone() {
        KiboPrefs.KEY_BORDERS.set(context, true)
        KiboPrefs.KEY_GAP_DP.set(context, 10)
        KiboPrefs.setGroupLocked(context, KiboPrefs.SettingsGroup.TYPING, true)
        KiboPrefs.setSwipeUpChoice(context, 'e', 'è')
        CustomLayouts.assignLetter(context, "IT", 0, 'p')
        ToolbarConfig.save(context, ToolbarConfig.items(context).onEach { it.enabled = it.tool.id == "undo" })
        PersonalWords.addOrUpdate(context, "Kibo", setOf("IT"), "kb")
        val dict = ImportedDictionaries.import(context, "ciao\nsole".toByteArray(), "mine.txt", setOf("IT", "ES"))!!
        ImportedDictionaries.toggle(context, dict.id)
        store("learned_words_v1", entry("ciao", "900", "IT"))
        val backup = export(everything = true)

        context = FakeContext(files.newFolder())
        KiboPrefs.THEME_MODE.set(context, KiboPrefs.THEME_LIGHT)
        assertEquals(SettingsBackup.Result(6, 1, 1, 1), SettingsBackup.import(context, backup))

        assertTrue(KiboPrefs.KEY_BORDERS.get(context))
        assertEquals(10, KiboPrefs.KEY_GAP_DP.get(context))
        assertEquals("left out of the backup, so reset", KiboPrefs.THEME_DYNAMIC, KiboPrefs.THEME_MODE.get(context))
        assertTrue(KiboPrefs.isGroupLocked(context, KiboPrefs.SettingsGroup.TYPING))
        assertEquals(mapOf('e' to 'è'), KiboPrefs.getSwipeUpChoices(context))
        assertEquals("pwertyuioq", CustomLayouts.letterRows(context, "IT").first())
        assertEquals(listOf("undo"), ToolbarConfig.visibleTools(context).map { it.id })
        assertEquals("Kibo", PersonalWords.matchShortcut(context, "KB", "it")?.word)
        assertNull(PersonalWords.matchShortcut(context, "kb", "EN"))
        val imported = ImportedDictionaries.list(context).single()
        assertEquals(listOf("mine.txt", 2, false, setOf("IT", "ES")), imported.run { listOf(displayName, wordCount, enabled, languages) })
        assertEquals(LearnedWord(900, setOf("IT")), LearnedWords.words(context)["ciao"])

        SettingsBackup.import(context, backup)
        assertEquals("importing twice adds nothing", 1, ImportedDictionaries.list(context).size)
        assertEquals(1, PersonalWords.list(context).size)
    }

    @Test
    fun userDataStaysOutOfABackupUnlessAsked() {
        PersonalWords.addOrUpdate(context, "Kibo")
        store("learned_words_v1", entry("ciao", "900", "IT"))
        val backup = export(everything = false)
        assertFalse(backup.contains("Kibo"))
        assertFalse(backup.contains("ciao"))
    }

    @Test
    fun aGroupResetClearsOnlyItsOwnSettings() {
        CustomLayouts.assignSymbol(context, 1, 0, '€')
        CustomLayouts.assignLetter(context, "IT", 0, 'p')
        KiboPrefs.setSwipeUpChoice(context, 'e', 'è')
        KiboPrefs.setAutoPairEnabled(context, "()", false)
        ToolbarConfig.save(context, ToolbarConfig.items(context).onEach { it.enabled = false })
        KiboPrefs.NUMBER_ROW.set(context, true)

        KiboPrefs.resetGroup(context, KiboPrefs.SettingsGroup.LAYOUT)
        assertEquals(
            setOf("swipe_up_choices", "auto_pairs", "toolbar_items_v1"),
            FakePreferences.all.keys
        )
        for (group in KiboPrefs.SettingsGroup.entries) KiboPrefs.resetGroup(context, group)
        assertEquals(emptySet<String>(), FakePreferences.all.keys)
    }

    @Test
    fun aSymbolTradesPlacesWithTheOneItReplaces() {
        CustomLayouts.assignSymbol(context, 1, 0, '~')
        assertEquals('~', CustomLayouts.sym1Chars(context)[0])
        assertEquals('@', CustomLayouts.sym2Chars(context)[0])
        CustomLayouts.reset(context)
        assertEquals(CustomLayouts.DEFAULT_SYM1_CHARS, CustomLayouts.sym1Chars(context))
    }

    @Test
    fun symbolPagesStoredWithOneKeyLessGiveWayToTheNewOnes() {
        store("custom_sym1_chars_v1", "@#€_&-+()*\"':;!?,.")
        store("custom_sym2_chars_v1", "~`|•√π÷×§Δ£¢¥^°={}\\%©®™✓[]<>")
        assertEquals(CustomLayouts.DEFAULT_SYM1_CHARS, CustomLayouts.sym1Chars(context))
        assertEquals(CustomLayouts.DEFAULT_SYM2_CHARS, CustomLayouts.sym2Chars(context))
    }

    @Test
    fun theSingleLetterOrderOfOldVersionsBecomesTheOneOfQwertyLanguages() {
        store("custom_letter_chars_v1", "pwertyuioqasdfghjklzxcvbnm")
        assertEquals("pwertyuioq", CustomLayouts.letterRows(context, "IT").first())
        assertEquals(KeyboardLayouts.defaultLetterRows("DE"), CustomLayouts.letterRows(context, "DE"))
        assertNull(stored("custom_letter_chars_v1"))
    }

    @Test
    fun toolsAddedByAnUpdateFollowTheOnesInTheUsersOrder() {
        store("toolbar_items_v1", "redo:1,undo:0,gone:1")
        val tools = ToolbarConfig.items(context)
        assertEquals(listOf("redo" to true, "undo" to false, "emoji" to true), tools.take(3).map { it.tool.id to it.enabled })
        assertEquals(ToolbarConfig.ALL_TOOLS.size, tools.size)
    }

    @Test
    fun aPersonalWordAddedAgainReplacesTheFirst() {
        PersonalWords.addOrUpdate(context, "kibo", setOf("IT"), "kb")
        val again = PersonalWords.addOrUpdate(context, " Kibo ", setOf("EN"), "k")!!
        assertEquals(listOf(again), PersonalWords.list(context))
        assertEquals("Kibo\tk\tEN", PersonalWords.exportTsv(context))
        PersonalWords.delete(context, again.id)
        assertNull(stored("personal_words_v1"))
    }

    @Test
    fun wordsLearnedBeforeLanguagesWereTrackedCountInAll() {
        store("learned_words_v1", entry("ciao", "900") + "\u001E" + entry("sole", "400", "IT"))
        val words = LearnedWords.words(context)
        assertEquals(LearnedWord(900, Languages.ALL), words["ciao"])
        assertFalse(words["sole"]!!.confirmed)
    }

    @Test
    fun forgettingAWordTakesItsPairsAlong() {
        store("learned_words_v1", entry("ciao", "900", "IT") + "\u001E" + entry("sole", "900", "IT"))
        LearnedWords.mergeHistory(
            context,
            listOf(entry("IT", "ciao", "mare", "2"), entry("IT", "il", "sole", "3"), entry("bel", "sole", "1")).joinToString("\u001E")
        )
        assertEquals(mapOf("mare" to 2, "sole" to 4), LearnedWords.uses(context))
        assertEquals("ciao\tmare\t2\t1\nil\tsole\t3\t1\nbel\tsole\t1\t31\n", LearnedWords.historyTsv(context))

        LearnedWords.forget(context, listOf("Ciao"))
        assertEquals(setOf("sole"), LearnedWords.words(context).keys)
        assertEquals(mapOf("sole" to 4), LearnedWords.uses(context))
    }
}
