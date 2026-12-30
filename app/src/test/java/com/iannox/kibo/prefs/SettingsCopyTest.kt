package com.iannox.kibo.prefs

import com.iannox.kibo.FakeContext
import com.iannox.kibo.settings.BackupSettings
import com.iannox.kibo.writing.WritingSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsCopyTest {

    @get:Rule
    val files = TemporaryFolder()

    private lateinit var context: FakeContext

    @Before
    fun setUp() {
        context = FakeContext(files.newFolder())
    }

    private fun resetTyping() {
        SettingsCopy.keep(context)
        SettingsGroup.TYPING.reset(context)
    }

    @Test
    fun aResetPageComesBackAsItWas() {
        WritingSettings.PAIR_TO_LETTERS.set(context, false)
        resetTyping()
        assertTrue(WritingSettings.PAIR_TO_LETTERS.get(context))
        SettingsCopy.swap(context)
        assertFalse(WritingSettings.PAIR_TO_LETTERS.get(context))
    }

    @Test
    fun goingBackCanBeUndoneToo() {
        WritingSettings.PAIR_TO_LETTERS.set(context, false)
        resetTyping()
        SettingsCopy.swap(context)
        SettingsCopy.swap(context)
        assertTrue(WritingSettings.PAIR_TO_LETTERS.get(context))
    }

    @Test
    fun whatIsNoSettingStaysAsItIs() {
        resetTyping()
        KiboPrefs.prefs(context).edit().putString("learned_words", "ciao").apply()
        SettingsCopy.swap(context)
        assertEquals("ciao", KiboPrefs.prefs(context).getString("learned_words", null))
    }

    @Test
    fun withoutCopiesTheOldOneIsNotOffered() {
        resetTyping()
        BackupSettings.COPY_BEFORE_RESET.set(context, false)
        SettingsCopy.keep(context)
        assertNull(SettingsCopy.madeAt(context))
    }
}
