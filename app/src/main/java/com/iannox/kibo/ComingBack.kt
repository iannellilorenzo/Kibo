package com.iannox.kibo

import android.os.SystemClock

/** Where the keyboard goes on from once a screen of Kibo's, opened from one of its panels, is done: Android closes both meanwhile. */
internal object ComingBack {
    /** The app's field may have to be tapped first. Any later, the user is up to something else. */
    private const val WAITS_MS = 15_000L

    private var panel: Panel? = null
    private var atMs = 0L

    fun to(panel: Panel) {
        this.panel = panel
        atMs = SystemClock.uptimeMillis()
    }

    /** Only once. */
    fun take(): Panel? = panel.takeIf { SystemClock.uptimeMillis() - atMs < WAITS_MS }.also { panel = null }
}
