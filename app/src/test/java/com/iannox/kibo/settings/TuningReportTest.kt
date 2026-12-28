package com.iannox.kibo.settings

import com.iannox.kibo.KrustBridge.GlideFit
import org.junit.Assert.assertEquals
import org.junit.Test

class TuningReportTest {
    private fun fit(changed: Boolean, spec: String) = GlideFit(changed, 0.8f, 0.85f, 0.9f, swipes = 200, spec, raw = "")

    @Test
    fun itTellsWhatBecameOfTheTuningInUse() {
        assertEquals(TuningResult.IMPROVED, TuningResult.of(fit(changed = true, "hit=2")))
        assertEquals(TuningResult.BACK_TO_DEFAULT, TuningResult.of(fit(changed = true, "")))
        assertEquals(TuningResult.KEPT_TUNING, TuningResult.of(fit(changed = false, "hit=2")))
        assertEquals(TuningResult.KEPT_DEFAULT, TuningResult.of(fit(changed = false, "")))
    }

    @Test
    fun aTimeIsToldInItsLargestUnit() {
        val minute = 60_000L
        assertEquals(Ago(1, Ago.Unit.MINUTES), Ago.of(5_000))
        assertEquals(Ago(59, Ago.Unit.MINUTES), Ago.of(59 * minute))
        assertEquals(Ago(1, Ago.Unit.HOURS), Ago.of(119 * minute))
        assertEquals(Ago(2, Ago.Unit.DAYS), Ago.of(50 * 60 * minute))
    }
}
