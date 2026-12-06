package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {

    private fun file(values: String) = """{"format":"kibo-settings","version":1,"values":{$values}}"""

    @Test
    fun rejectsAnythingThatIsNotAKiboSettingsFile() {
        assertNull(KiboPrefs.parseSettings("not json"))
        assertNull(KiboPrefs.parseSettings("""{"format":"other","values":{}}"""))
        assertNull(KiboPrefs.parseSettings("""{"format":"kibo-settings"}"""))
        assertNull(KiboPrefs.parseSettings("[]"))
    }

    @Test
    fun appliesValuesOfTheRightType() {
        val parsed = KiboPrefs.parseSettings(file(
            """"key_borders":true,"key_gap_dp":10,"custom_letter_chars_v1":"azertyuiopqsdfghjklmwxcvbn""""
        ))!!
        assertEquals(true, parsed["key_borders"])
        assertEquals(10, parsed["key_gap_dp"])
        assertEquals("azertyuiopqsdfghjklmwxcvbn", parsed["custom_letter_chars_v1"])
    }

    @Test
    fun settingsLeftOutOfTheFileAreReset() {
        val parsed = KiboPrefs.parseSettings(file(""""key_borders":true"""))!!
        assertTrue(parsed.containsKey("theme_mode"))
        assertNull(parsed["theme_mode"])
    }

    @Test
    fun wronglyTypedValuesKeepTheCurrentSetting() {
        val parsed = KiboPrefs.parseSettings(file(
            """"key_borders":"yes","key_gap_dp":1.5,"theme_mode":"dark","toolbar_items_v1":42"""
        ))!!
        for (key in listOf("key_borders", "key_gap_dp", "theme_mode", "toolbar_items_v1")) {
            assertFalse(key, parsed.containsKey(key))
        }
    }

    @Test
    fun userDataInTheFileIsIgnored() {
        val parsed = KiboPrefs.parseSettings(file(
            """"learned_words_v1":"ciao","clipboard_history_v4":"secret","blocked_words":"x""""
        ))!!
        for (key in listOf("learned_words_v1", "clipboard_history_v4", "blocked_words")) {
            assertFalse(key, parsed.containsKey(key))
        }
    }
}
