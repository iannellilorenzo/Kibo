package com.iannox.kibo.keyboard

import android.view.HapticFeedbackConstants
import com.iannox.kibo.KrustBridge
import kotlin.math.abs

/**
 * All the keys as a trackpad, from when one given that tool is held until its finger lifts: the
 * cursor goes where the finger does, and a second finger makes it select.
 */
internal class KeysTrackpad(private val keyboard: TouchedKeyboard) {
    var speedPct = 100

    /** The one that moves the cursor, -1 for none. */
    private var finger = -1
    val isActive get() = finger != -1

    // From where the next step counts; not a number until the finger moves.
    private var fromX = Float.NaN
    private var fromY = 0f
    private var selects = false

    fun start(pointerId: Int) {
        finger = pointerId
        fromX = Float.NaN
        selects = false
        keyboard.haptic(HapticFeedbackConstants.LONG_PRESS)
        keyboard.showTrackpad(true)
    }

    /** Another finger landed: the next moves select, or no longer do. */
    fun toggleSelecting() {
        selects = !selects
        keyboard.edit(EditorTool.TOGGLE_SELECT)
        keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun move(pointerId: Int, x: Float, y: Float) {
        if (pointerId != finger) return
        if (fromX.isNaN()) {
            fromX = x
            fromY = y
            return
        }
        val across = keyboard.px(CHAR_DP) * 100 / speedPct
        val chars = ((x - fromX) / across).toInt()
        if (chars != 0) {
            fromX += chars * across
            // A finger going along a line never does it quite straight, and would end up on another one.
            fromY += (y - fromY) * 0.3f
            tick(keyboard.perform(KrustBridge.ACTION_MOVE_CURSOR, chars))
        }
        val down = keyboard.px(LINE_DP) * 100 / speedPct
        val lines = ((y - fromY) / down).toInt()
        if (lines != 0) {
            fromY += lines * down
            fromX = x
            repeat(abs(lines)) { tick(keyboard.edit(if (lines > 0) EditorTool.LINE_DOWN else EditorTool.LINE_UP)) }
        }
    }

    private fun tick(moved: Boolean) {
        if (moved) keyboard.haptic(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun lift(pointerId: Int) {
        if (pointerId == finger) end()
    }

    /** What was selected stays so. */
    fun end() {
        if (!isActive) return
        finger = -1
        keyboard.showTrackpad(false)
        if (selects) keyboard.edit(StopSelecting)
    }

    private companion object {
        const val CHAR_DP = 9
        const val LINE_DP = 24
    }
}
