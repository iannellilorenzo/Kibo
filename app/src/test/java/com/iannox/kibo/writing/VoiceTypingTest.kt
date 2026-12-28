package com.iannox.kibo.writing

import com.iannox.kibo.writing.VoiceTyping.Voice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTypingTest {
    private fun voice(ime: String, language: String?, preinstalled: Boolean = true, enabled: Boolean = false) =
        Voice(ime, null, language, preinstalled, enabled)

    private val google = listOf(voice("google", "EN", enabled = true), voice("google", "IT"), voice("google", "DE"))

    @Test
    fun theLanguageBeingWrittenIsTheOneListenedFor() {
        assertEquals("IT", VoiceTyping.best(google, "IT")?.language)
    }

    @Test
    fun aLanguageItDoesNotListenForFallsBackToOneThatIsOn() {
        assertEquals("EN", VoiceTyping.best(google.reversed(), "FR")?.language)
    }

    @Test
    fun anAppInstalledForItComesBeforeThePhonesOwn() {
        assertEquals("futo", VoiceTyping.best(google + voice("futo", null, preinstalled = false, enabled = true), "IT")?.imeId)
    }

    @Test
    fun withNoVoiceKeyboardThereIsNone() {
        assertNull(VoiceTyping.best(emptyList(), "IT"))
    }
}
