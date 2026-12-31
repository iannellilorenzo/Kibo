package com.iannox.kibo.stickers

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TunableSoundTest {
    private fun tone(peak: Int, ms: Int = 2_000, from: Int = 0) =
        StickerSound.Heard(ShortArray(StickerSound.samplesIn(ms)) { if (it < from) 0 else (sin(it * 2 * PI / 100) * peak).toInt().toShort() }, 1)

    @Test
    fun whatIsFaintIsMadeLouderAndWhatIsLoudQuieter() {
        assertEquals(500, TunableSound.evenPct(tone(1_400)))
        assertEquals(100, TunableSound.evenPct(tone(7_400)))
        assertEquals(20, TunableSound.evenPct(tone(32_000)))
    }

    @Test
    fun silenceIsNotWhatTellsHowLoudItIs() {
        assertEquals(TunableSound.evenPct(tone(3_000)), TunableSound.evenPct(tone(3_000, from = StickerSound.samplesIn(1_500))))
        assertEquals(100, TunableSound.evenPct(tone(0)))
    }

    @Test
    fun itNeverDistorts() {
        // Faint, but for a hundredth of it.
        val spiky = StickerSound.Heard(ShortArray(StickerSound.samplesIn(2_000)) { if (it % 100 == 0) 20_000 else if (it % 2 == 0) 500 else -500 }, 1)
        assertTrue(TunableSound.evenPct(spiky) * 20_000 / 100 <= Short.MAX_VALUE)
    }
}
