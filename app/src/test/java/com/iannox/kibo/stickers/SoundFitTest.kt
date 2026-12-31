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
    fun aPartIsTakenOfAllItsChannels() {
        val sound = StickerSound.Heard(ShortArray(StickerSound.samplesIn(1_000) * 2) { it.toShort() }, 2)
        val part = sound.part(500, 200)!!
        assertEquals(200, part.lengthMs)
        assertEquals(sound.samples[StickerSound.samplesIn(500) * 2], part.samples[0])
        assertEquals(500, sound.part(500, 5_000)?.lengthMs)
        assertEquals(null, sound.part(1_000, 500))
    }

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

    private fun at(samples: ShortArray, ms: Int) = samples[StickerSound.samplesIn(ms)].toInt()

    @Test
    fun itComesAndGoesAsSlowlyAsAskedWhereItIsHeard() {
        val tuned = SoundFit(tune = SoundTune(volumePct = 150, fadeInMs = 1_000, fadeOutMs = 2_000)).fill(sound(6_000), 10_000)
        assertEquals(listOf(0, 750, 1_500, 750, 0), listOf(0, 500, 2_000, 5_000, 8_000).map { at(tuned, it) })
        val again = repeat.copy(tune = SoundTune(fadeOutMs = 2_000)).fill(sound(3_000), 10_000)
        assertEquals("only at the end of all of it", listOf(1_000, 500), listOf(4_000, 9_000).map { at(again, it) })
    }

    @Test
    fun howeverLoudItIsStillASound() {
        val loud = StickerSound.Heard(ShortArray(StickerSound.samplesIn(1_000)) { if (it % 2 == 0) 30_000 else -30_000 }, 1)
        val filled = SoundFit(tune = SoundTune(volumePct = 200)).fill(loud, 1_000)
        assertEquals(listOf(Short.MAX_VALUE, Short.MIN_VALUE), filled.slice(100..101))
        assertEquals(Short.MAX_VALUE, StickerSound.mixed(loud, loud, 100, 0).samples[2_000])
    }

    @Test
    fun madeTenTimesAsLoudItIsHeardDistortedAndNothingIsLostForTheNextTime() {
        val quiet = StickerSound.Heard(ShortArray(StickerSound.samplesIn(1_000)) { if (it % 2 == 0) 2_000 else -6_000 }, 1)
        assertEquals(listOf<Short>(20_000, Short.MIN_VALUE), StickerSound.tuned(quiet, SoundTune(volumePct = 1000)).samples.slice(100..101))
        assertEquals(listOf<Short>(1_000, -3_000), StickerSound.tuned(quiet, SoundTune(volumePct = 50)).samples.slice(100..101))
    }

    @Test
    fun whatIsBeneathStartsOverWithThePictures() {
        val under = StickerSound.Heard(ShortArray(StickerSound.samplesIn(2_000) * 2) { if (it % 2 == 0) 400 else 800 }, 2)
        val mixed = StickerSound.mixed(sound(10_000), under, 50, everyMs = 4_000)
        assertEquals(2, mixed.channels)
        fun heard(ms: Int) = StickerSound.samplesIn(ms).let { mixed.samples[it * 2].toInt() to mixed.samples[it * 2 + 1].toInt() }
        assertEquals(listOf(1_200 to 1_400, 1_000 to 1_000, 1_200 to 1_400, 1_000 to 1_000), listOf(1_000, 3_000, 5_000, 7_000).map(::heard))
        assertEquals(10_000, mixed.lengthMs)
    }

    @Test
    fun aTuneIsReadAsItWasWrittenAndNeverOutOfItsLimits() {
        val fit = SoundFit(cutsLonger = true, tune = SoundTune(140, 300, 1_200), ownPct = 35)
        assertEquals(fit, SoundFit.read(fit.write()))
        assertEquals("", SoundTune().write())
        assertEquals(SoundFit(tune = SoundTune(1000, 0, SoundTune.MAX_FADE_MS), ownPct = 100), SoundFit.read("volume=9000 in=-5 out=99999 own=400 later=1"))
    }

    @Test
    fun theChoiceIsReadAsItWasWritten() {
        for (fit in listOf(SoundFit(), cut, repeat, SoundFit(cutsLonger = true, repeatsShorter = true))) assertEquals(fit, SoundFit.read(fit.write()))
        assertEquals("as before there was one", SoundFit(), SoundFit.read(""))
    }
}
