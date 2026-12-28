package com.iannox.kibo.settings

import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.prefs.KiboPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsRegistryTest {

    private val settings = KiboPrefs.areas.flatMap { it.settings }

    /** One that is not would be left out of backups and resets, and nothing else would tell. */
    @Test
    fun everyAreaIsListed() {
        val declared = File("src/main/java").walk().filter { it.extension == "kt" }
            .mapNotNull { Regex("object (\\w+) : SettingsArea\\(").find(it.readText())?.groupValues?.get(1) }.toSet()
        assertEquals(declared, KiboPrefs.areas.map { it.javaClass.simpleName }.toSet())
    }

    @Test
    fun everyKeyIsDeclaredOnce() {
        val duplicates = settings.groupBy { it.key }.filterValues { it.size > 1 }.keys
        assertEquals(emptySet<String>(), duplicates)
    }

    @Test
    fun intDefaultsLieInTheirRange() {
        for (setting in settings.filterIsInstance<IntSetting>()) {
            assertTrue(setting.key, setting.default in setting.min..setting.max)
        }
    }

    @Test
    fun backupsCarryEverySettingAGroupResets() {
        val portableKeys = settings.filter { it.portable }.map { it.key }.toSet()
        // Tuning results are device state: a reset clears them, a backup must not carry them.
        val deviceState = setOf("glide_misread_words")
        val resetOnly = settings.filter { it.group != null && it.key !in portableKeys }.map { it.key }.toSet()
        assertEquals(deviceState, resetOnly)
    }
}
