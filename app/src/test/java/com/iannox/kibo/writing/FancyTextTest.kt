package com.iannox.kibo.writing

import com.iannox.kibo.writing.FancyText.Style
import org.junit.Assert.assertEquals
import org.junit.Test

class FancyTextTest {
    @Test
    fun everyStyleHasItsOwnLetters() {
        assertEquals("𝗖𝗶𝗮𝗼 𝟮𝟬", FancyText.toggle("Ciao 20", Style.BOLD))
        assertEquals("𝘊𝘪𝘢𝘰 20", FancyText.toggle("Ciao 20", Style.ITALIC))
        assertEquals("𝓒𝓲𝓪𝓸", FancyText.toggle("Ciao", Style.SCRIPT))
        assertEquals("𝕮𝖎𝖆𝖔", FancyText.toggle("Ciao", Style.GOTHIC))
        assertEquals("ℂ𝕚𝕒𝕠", FancyText.toggle("Ciao", Style.OUTLINED))
        assertEquals("𝙲𝚒𝚊𝚘", FancyText.toggle("Ciao", Style.TYPEWRITER))
        assertEquals("Ⓒⓘⓐⓞ ②⓪", FancyText.toggle("Ciao 20", Style.CIRCLED))
        assertEquals("🄲🄸🄰🄾", FancyText.toggle("Ciao", Style.SQUARED))
        assertEquals("Ｃｉａｏ", FancyText.toggle("Ciao", Style.WIDE))
        assertEquals("Cɪᴀᴏ", FancyText.toggle("Ciao", Style.SMALL_CAPS))
    }

    @Test
    fun theSameStyleAgainTakesItOff() {
        for (style in Style.entries - Style.SQUARED) {
            assertEquals(style.name, "Perché No, Zio? 1920", FancyText.toggle(FancyText.toggle("Perché No, Zio? 1920", style), style))
        }
        assertEquals("CIAO", FancyText.toggle(FancyText.toggle("ciao", Style.SQUARED), Style.SQUARED))
    }

    @Test
    fun oneStyleTakesThePlaceOfAnother() {
        assertEquals("𝓒𝓲𝓪𝓸", FancyText.toggle(FancyText.toggle("Ciao", Style.CIRCLED), Style.SCRIPT))
        assertEquals("only in part", "𝗖𝗶𝗮𝗼", FancyText.toggle("𝗖𝗶ao", Style.BOLD))
    }

    @Test
    fun accentsStayOverTheirLettersAndTheRestAsItIs() {
        assertEquals("𝗲\u0300 😀!", FancyText.toggle("è 😀!", Style.BOLD))
        assertEquals("è 😀!", FancyText.toggle("𝗲\u0300 😀!", Style.BOLD))
    }

    @Test
    fun lettersOfOtherAlphabetsStayWhole() {
        assertEquals("𝗰𝗶𝗮𝗼 й 한 が", FancyText.toggle("ciao й 한 が", Style.BOLD))
        assertEquals("й 한 が", FancyText.toggle("й 한 が", Style.BOLD))
    }
}
