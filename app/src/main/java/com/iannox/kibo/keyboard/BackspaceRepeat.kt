package com.iannox.kibo.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.ui.Timer

/** Backspace held down: it goes on deleting, by the word after a while. */
internal class BackspaceRepeat(private val keyboard: TouchedKeyboard, private val timer: Timer) {
    private var charMs = 0L
    private var wordMs = 0L
    private var byWord = false

    private var isHeld = false
    private var ticks = 0
    private val tick = object : Runnable {
        override fun run() {
            ticks++
            val word = byWord && ticks > CHARS_BEFORE_WORDS
            if (keyboard.perform(if (word) KrustBridge.ACTION_DELETE_WORD else KrustBridge.ACTION_BACKSPACE, 0)) {
                keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            // Deleting may have let go of the key, by rebuilding the page.
            if (isHeld) timer.start(this, if (word) wordMs else charMs)
        }
    }

    fun reloadPreferences(context: Context) {
        charMs = FeedbackSettings.BACKSPACE_CHAR_SPEED_MS.get(context).toLong()
        wordMs = FeedbackSettings.BACKSPACE_WORD_SPEED_MS.get(context).toLong()
        byWord = FeedbackSettings.BACKSPACE_BY_WORD.get(context)
    }

    fun start() {
        isHeld = true
        ticks = 0
        timer.start(tick, HOLD_MS)
    }

    fun stop() {
        isHeld = false
        timer.cancel(tick)
    }

    private companion object {
        const val HOLD_MS = 400L
        const val CHARS_BEFORE_WORDS = 20
    }
}
