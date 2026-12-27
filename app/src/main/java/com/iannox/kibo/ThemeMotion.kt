package com.iannox.kibo

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

/** Whether the photos of the themes that can move do. */
internal object ThemeMotion {
    fun isOn(context: Context): Boolean {
        if (!KiboPrefs.THEME_MOTION.get(context) || !ValueAnimator.areAnimatorsEnabled()) return false
        val limit = KiboPrefs.THEME_MOTION_BATTERY_PCT.get(context)
        if (limit == 0) return true
        // What was last told about the battery, without waiting for more.
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return true
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return hasPower(
            limit, level, isCharging = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            isSaving = context.getSystemService(PowerManager::class.java).isPowerSaveMode
        )
    }

    fun hasPower(limitPct: Int, levelPct: Int, isCharging: Boolean, isSaving: Boolean) = isCharging || !isSaving && levelPct >= limitPct
}
