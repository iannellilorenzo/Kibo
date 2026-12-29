package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.ui.PointerHold
import com.iannox.kibo.ui.Timer

/** The holds and swipes up the user gave a tool to, followed from the only finger down. */
internal class KeyToolGestures(private val keyboard: TouchedKeyboard, timer: Timer, private val onHeld: (ToolAction) -> Unit) {
    // A list, gone through by index: a map would allocate an iterator at every touch.
    private var assigned: List<Pair<KeyGesture, ToolbarTool>> = emptyList()

    /** Enter's tap is then told apart from its gesture only once the finger lifts. */
    var enterHasOne = false
        private set

    /** What holding the key under the finger runs, and what a swipe up on it does. */
    private var heldTool: ToolAction? = null
    private var swipedTool: ToolAction? = null
    private val hold = PointerHold(timer) { heldTool?.let(onHeld) }
    private val swipe = SwipeUpTracker()

    fun reloadPreferences(context: Context) {
        assigned = KeyGestures.assigned(context).toList()
        enterHasOne = assigned.any { (gesture) -> gesture.code == KrustBridge.KEY_ENTER }
    }

    /** Follows the finger that landed on [key], [alone] or it is just typing. */
    fun await(pointerId: Int, key: Int, x: Float, y: Float, time: Long, alone: Boolean) {
        swipe.disarm()
        if (!alone) return
        val code = keyboard.codeOf(key)
        for (i in assigned.indices) {
            val (gesture, tool) = assigned[i]
            if (gesture.code != code || gesture.offersSigns) continue
            if (gesture.isHold) {
                heldTool = tool.action
                hold.start(pointerId, x, y, HOLD_MS, keyboard.px(10))
            } else {
                swipedTool = tool.action
                swipe.arm(pointerId, key, x, y, time)
            }
        }
    }

    /** What holding the key of [code] runs in place of offering its signs, if anything. */
    fun insteadOfSigns(code: Int): ToolAction? {
        // In an address they are its endings, and what else it needs.
        if (keyboard.inAddress) return null
        return assigned.find { (gesture) -> gesture.code == code && gesture.offersSigns }?.second?.action
    }

    fun awaitsSwipeOf(pointerId: Int) = pointerId == swipe.pointerId

    /** Whether [finger] may still turn out to swipe up. */
    fun maySwipe(finger: FingerMove) = awaitsSwipeOf(finger.pointerId) && swipe.mayComplete(finger.time, widthOf(swipe.keyIdx))

    // Narrower than the space bar: aside, a finger on it moves the cursor.
    private fun widthOf(key: Int) = minOf(keyboard.keyWidth(key), keyboard.keyHeight(key))

    fun move(finger: FingerMove) {
        hold.move(finger.pointerId, finger.x, finger.y)
        if (awaitsSwipeOf(finger.pointerId)) swipe.track(finger)
    }

    fun endHold(pointerId: Int) = hold.release(pointerId)

    /** The tool that lifting the finger off [key] there runs in place of the key, if it swiped up. */
    fun endSwipe(pointerId: Int, key: Int, x: Float, y: Float, time: Long, alone: Boolean): ToolAction? {
        if (!awaitsSwipeOf(pointerId)) return null
        swipe.disarm()
        return swipedTool.takeIf { alone && swipe.completesAt(x, y, time, widthOf(key), keyboard.keyHeight(key)) }
    }

    fun forgetSwipe() = swipe.disarm()

    fun cancel() {
        hold.cancel()
        swipe.disarm()
    }

    private companion object {
        // Held this long without drifting, a key runs the tool given to it instead of typing.
        const val HOLD_MS = 420L
    }
}
