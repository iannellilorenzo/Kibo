package com.iannox.kibo.stickers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundFitTest {
    private val cut = SoundFit(cutsLonger = true)
    private val repeat = SoundFit(repeatsShorter = true)

    private fun sound(ms: Int, channels: Int = 1) = StickerSound.Heard(ShortArray(StickerSound.samplesIn(ms) * channels) { 1000 }, channels)

    /** Where [fit] leaves something to hear, in ms, of a sound of [soundMs] in a video of [lastsMs]. */
    private fun heardMs(fit: SoundFit, soundMs: Int, lastsMs: Int) =
        fit.fill(sound(soundMs), lastsMs).indexOfLast { it.toInt() != 0 } * 1000L / StickerSound.samplesIn(1000)

    @Test
    fun aLongerSoundKeepsTheStickerGoingUnlessItIsCut() {
        assertEquals(13_040, SoundFit().lastsMs(10_000, 13_000, 80))
        assertEquals(10_000, cut.lastsMs(10_000, 13_000, 80))
        assertEquals("the choice is for the other case", 13_040, repeat.lastsMs(10_000, 13_000, 80))
    }

    @Test
    fun aShorterSoundNeverShortensTheSticker() {
        for (fit in listOf(SoundFit(), cut, repeat)) assertEquals(10_000, fit.lastsMs(10_000, 3_000, 80))
    }

    @Test
    fun whatEncodingAddsIsNoReasonToGoOn() {
        assertEquals(5_040, SoundFit().lastsMs(5_000, 5_046, 80))
        assertFalse(SoundFit.differ(5_000, 5_046))
        assertTrue(SoundFit.differ(5_000, 5_500))
    }

    @Test
    fun aStillPictureLastsAsLongAsItsSound() {
        assertFalse(SoundFit.differ(0, 4_000))
        for (fit in listOf(SoundFit(), cut, repeat)) assertEquals(4_000, fit.lastsMs(0, 4_000, 80))
    }

    @Test
    fun noVideoIsTooShortOrTooLong() {
        assertEquals(1_040, SoundFit().lastsMs(0, 200, 80))
        assertEquals(1_040, SoundFit().lastsMs(500, 300, 80))
        assertEquals(15_040, SoundFit().lastsMs(40_000, 3_000, 80))
        assertEquals(15_040, SoundFit().lastsMs(2_000, 60_000, 80))
    }

    @Test
    fun theSoundIsAsLongAsTheVideoWhateverHappens() {
        for (fit in listOf(SoundFit(), cut, repeat)) for (soundMs in listOf(1, 700, 3_000, 13_000)) for (channels in 1..2) {
            assertEquals("$fit $soundMs", StickerSound.samplesIn(5_040) * channels, fit.fill(sound(soundMs, channels), 5_040).size)
        }
    }

    @Test
    fun whatIsLeftIsSilentOrHeardAgain() {
        assertEquals(3_000.0, heardMs(SoundFit(), 3_000, 10_000).toDouble(), 5.0)
        assertEquals(10_000.0, heardMs(repeat, 3_000, 10_000).toDouble(), 5.0)
        assertEquals("not for a last instant", 9_950.0, heardMs(repeat, 1_990, 10_000).toDouble(), 5.0)
        assertEquals("nor if it is about as long", 9_900.0, heardMs(repeat, 9_900, 10_000).toDouble(), 5.0)
    }

    @Test
    fun aCutSoundFadesInsteadOfClicking() {
        val filled = cut.fill(sound(13_000), 10_000)
        assertEquals(1000, filled[filled.size / 2].toInt())
        assertTrue(filled.last() < 10)
    }

    @Test
    fun theChoiceIsReadAsItWasWritten() {
        for (fit in listOf(SoundFit(), cut, repeat, SoundFit(cutsLonger = true, repeatsShorter = true))) assertEquals(fit, SoundFit.read(fit.write()))
        assertEquals("as before there was one", SoundFit(), SoundFit.read(""))
    }
}
