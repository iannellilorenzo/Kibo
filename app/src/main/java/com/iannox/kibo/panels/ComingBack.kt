package com.iannox.kibo.panels

import android.os.SystemClock

/** Where the keyboard goes on from once a screen of Kibo's, opened from one of its panels, is done: Android closes both meanwhile. */
internal object ComingBack {
    /** The app's field may have to be tapped first. Any later, the user is up to something else. */
    private const val WAITS_MS = 15_000L

    private var panel: Panel? = null
    private var text: String? = null
    private var app: String? = null
    private var atMs = 0L
    private val isInTime get() = SystemClock.uptimeMillis() - atMs < WAITS_MS

    fun to(panel: Panel) {
        this.panel = panel
        atMs = SystemClock.uptimeMillis()
    }

    /** With a [text] to paste, meant for that [app] and no other. */
    fun with(text: String, app: String?) {
        this.text = text
        this.app = app
        atMs = SystemClock.uptimeMillis()
    }

    /** Only once. */
    fun take(): Panel? = panel.takeIf { isInTime }.also { panel = null }

    /** What to paste in [app], where the keyboard is now: only once. On its way there it may be over Kibo's own screen for a moment. */
    fun takeText(app: String?): String? {
        if (isInTime && app != this.app) return null
        return text.takeIf { isInTime }.also { text = null }
    }
}
