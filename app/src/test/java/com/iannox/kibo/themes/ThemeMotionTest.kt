package com.iannox.kibo.themes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeMotionTest {
    @Test
    fun aLowBatteryStopsIt() {
        assertTrue(ThemeMotion.hasPower(limitPct = 20, levelPct = 20, isCharging = false, isSaving = false))
        assertFalse(ThemeMotion.hasPower(limitPct = 20, levelPct = 19, isCharging = false, isSaving = false))
    }

    @Test
    fun savingPowerStopsItAtAnyCharge() = assertFalse(ThemeMotion.hasPower(limitPct = 20, levelPct = 90, isCharging = false, isSaving = true))

    @Test
    fun chargingItGoesOn() = assertTrue(ThemeMotion.hasPower(limitPct = 20, levelPct = 5, isCharging = true, isSaving = false))
}
