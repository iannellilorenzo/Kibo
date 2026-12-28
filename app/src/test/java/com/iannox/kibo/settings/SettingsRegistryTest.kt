package com.iannox.kibo.settings

import com.iannox.kibo.KiboPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRegistryTest {

    private val settings = KiboPrefs.allSettings

    @Test
    fun everyKeyIsDeclaredOnce() {
        val duplicates = settings.groupBy { it.key }.filterValues { it.size > 1 }.keys
        assertEquals(emptySet<String>(), duplicates)
    }

    @Test
    fun intDefaultsLieInTheirRange() {
        for (setting in settings.filterIsInstance<KiboPrefs.IntSetting>()) {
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
