package com.iannox.kibo.settings

import com.iannox.kibo.prefs.mergeOlder
import com.iannox.kibo.words.Languages
import com.iannox.kibo.words.PersonalWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {

    private fun file(values: String) = """{"format":"kibo-settings","version":1,"values":{$values}}"""

    @Test
    fun rejectsAnythingThatIsNotAKiboSettingsFile() {
        assertNull(SettingsBackup.parseSettings("not json"))
        assertNull(SettingsBackup.parseSettings("""{"format":"other","values":{}}"""))
        assertNull(SettingsBackup.parseSettings("""{"format":"kibo-settings"}"""))
        assertNull(SettingsBackup.parseSettings("[]"))
    }

    @Test
    fun appliesValuesOfTheRightType() {
        val parsed = SettingsBackup.parseSettings(file(
            """"key_borders":true,"key_gap_dp":10,"custom_letter_chars_v1":"azertyuiopqsdfghjklmwxcvbn""""
        ))!!
        assertEquals(true, parsed["key_borders"])
        assertEquals(10, parsed["key_gap_dp"])
        assertEquals("azertyuiopqsdfghjklmwxcvbn", parsed["custom_letter_chars_v1"])
    }

    @Test
    fun settingsLeftOutOfTheFileAreReset() {
        val parsed = SettingsBackup.parseSettings(file(""""key_borders":true"""))!!
        assertTrue(parsed.containsKey("theme_mode"))
        assertNull(parsed["theme_mode"])
    }

    @Test
    fun wronglyTypedValuesKeepTheCurrentSetting() {
        val parsed = SettingsBackup.parseSettings(file(
            """"key_borders":"yes","key_gap_dp":1.5,"theme_mode":"dark","toolbar_items_v1":42"""
        ))!!
        for (key in listOf("key_borders", "key_gap_dp", "theme_mode", "toolbar_items_v1")) {
            assertFalse(key, parsed.containsKey(key))
        }
    }

    @Test
    fun personalWordListsAreReadWithOrWithoutColumns() {
        val words = PersonalWords.parseList(
            "# mine\r\nKibo\tkb\tIT,ES\r\nNew York\t\tALL\r\n\r\nciao 900\r\nsole\tsl", setOf("EN")
        )
        assertEquals(listOf("Kibo", "New York", "ciao", "sole"), words.map { it.word })
        assertEquals(listOf("kb", "", "", "sl"), words.map { it.shortcut })
        assertEquals(listOf(setOf("IT", "ES"), Languages.ALL, setOf("EN"), setOf("EN")), words.map { it.languages })
    }

    @Test
    fun personalWordsAreReadCleanedAndBlankOnesDropped() {
        val json = """{"format":"kibo-settings","version":2,"values":{},"personalWords":[""" +
            """{"word":" Kibo ","languages":"IT,ES","shortcut":"kb"},{"word":"  "},{"word":"ciao"}]}"""
        val words = SettingsBackup.parsePersonalWords(json)
        assertEquals(listOf("Kibo", "ciao"), words.map { it.word })
        assertEquals(setOf("IT", "ES"), words[0].languages)
        assertEquals("kb", words[0].shortcut)
        assertEquals(Languages.ALL, words[1].languages)
        assertTrue(SettingsBackup.parsePersonalWords(file("")).isEmpty())
    }

    @Test
    fun perLanguageLayoutsTravelWithTheSettings() {
        val parsed = SettingsBackup.parseSettings(file(""""letter_rows_ES":"qwertyuiop\nasdfghjklñ\nzxcvbnm""""))!!
        assertEquals("qwertyuiop\nasdfghjklñ\nzxcvbnm", parsed["letter_rows_ES"])
        assertTrue(parsed.containsKey("letter_rows_IT"))
    }

    @Test
    fun autoPairsTravelWithTheSettings() {
        assertEquals("(<", SettingsBackup.parseSettings(file(""""auto_pairs":"(<""""))!!["auto_pairs"])
        // Every pair switched off is a choice too, not the default.
        assertEquals("", SettingsBackup.parseSettings(file(""""auto_pairs":"""""))!!["auto_pairs"])
        val untouched = SettingsBackup.parseSettings(file(""))!!
        assertTrue(untouched.containsKey("auto_pairs"))
        assertNull(untouched["auto_pairs"])
    }

    @Test
    fun learnedWordsAreReadOnlyFromTheirOwnPart() {
        val json = """{"format":"kibo-settings","version":2,"values":{"learned_words_v1":"x"},""" +
            """"learned":{"learned_words_v1":"ciao","blocked_words":7,"theme_mode":"1"}}"""
        assertEquals(mapOf("learned_words_v1" to "ciao"), SettingsBackup.parseLearned(json))
        assertTrue(SettingsBackup.parseLearned(file("")).isEmpty())
    }

    @Test
    fun mergedEntriesKeepTheOnesHereLongest() {
        val here = mapOf("a" to 5, "b" to 1)
        val there = mapOf("c" to 2, "b" to 9, "d" to 4)
        val merged = mergeOlder(here, there, 3) { x, y -> maxOf(x, y) }
        assertEquals(listOf("d" to 4, "a" to 5, "b" to 9), merged.toList())
        assertEquals(merged, mergeOlder(merged, there, 3) { x, y -> maxOf(x, y) })
    }

    @Test
    fun userDataInTheFileIsIgnored() {
        val parsed = SettingsBackup.parseSettings(file(
            """"learned_words_v1":"ciao","clipboard_history_v4":"secret","blocked_words":"x""""
        ))!!
        for (key in listOf("learned_words_v1", "clipboard_history_v4", "blocked_words")) {
            assertFalse(key, parsed.containsKey(key))
        }
    }
}
