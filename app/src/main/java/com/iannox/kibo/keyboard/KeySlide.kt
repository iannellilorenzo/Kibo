package com.iannox.kibo.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import kotlin.math.hypot

/** A finger that goes from ?123 or Shift to another key without lifting: it writes the one it lifts from. */
internal class KeySlide(private val keyboard: TouchedKeyboard, private val showPreview: (key: Int) -> Unit) {
    var fromSymbols = true
        private set
    private var fromShift = true

    private var finger = -1
    private var downX = 0f
    private var downY = 0f

    /** Whether the finger is choosing a key, and no longer just pressing the one it landed on. */
    var isActive = false
        private set
    private var hasLeft = false

    /** The key under it, -1 for none, and where on it the finger is. */
    private var key = -1
    var x = 0f
        private set
    var y = 0f
        private set

    fun reloadPreferences(context: Context) {
        fromSymbols = FeedbackSettings.SLIDE_SYMBOLS.get(context)
        fromShift = FeedbackSettings.SLIDE_SHIFT.get(context)
    }

    fun awaitFromSymbols(pointerId: Int, x: Float, y: Float) = await(pointerId, x, y, fromSymbols)
    fun awaitFromShift(pointerId: Int, x: Float, y: Float) = await(pointerId, x, y, fromShift)

    private fun await(pointerId: Int, x: Float, y: Float, enabled: Boolean) {
        finger = if (enabled) pointerId else -1
        downX = x
        downY = y
    }

    fun follows(pointerId: Int) = isActive && pointerId == finger

    /** Whether the finger, awaited, is now on another key than [landed]. */
    fun startsAt(pointerId: Int, landed: Int, x: Float, y: Float) =
        pointerId == finger && !isActive && isAway(x, y) && keyboard.keyAt(x, y) != landed

    /** Near where it landed, a finger that trembles chooses nothing. */
    private fun isAway(x: Float, y: Float) = hypot(x - downX, y - downY) > keyboard.px(AWAY_DP)

    /** The page the finger is to choose from is there. */
    fun start(pointerId: Int) {
        finger = pointerId
        isActive = true
        hasLeft = false
    }

    fun move(x: Float, y: Float) {
        if (!hasLeft && !isAway(x, y)) return
        hasLeft = true
        this.x = x
        this.y = y
        val under = keyboard.keyAt(x, y)
        if (under == key) return
        if (key != -1) keyboard.showReleased(key)
        key = under
        if (keyboard.codeOf(under) == 0) return keyboard.hidePreview()
        keyboard.showPressed(under, x, y)
        keyboard.haptic(HapticFeedbackConstants.CLOCK_TICK)
        if (keyboard.codeOf(under) > 0) showPreview(under) else keyboard.hidePreview()
    }

    /** The key the finger lifted from, -1 for none. */
    fun finish(): Int = key.also { cancel() }

    fun cancel() {
        if (key != -1) keyboard.showReleased(key)
        key = -1
        finger = -1
        isActive = false
    }

    private companion object {
        const val AWAY_DP = 24
    }
}
