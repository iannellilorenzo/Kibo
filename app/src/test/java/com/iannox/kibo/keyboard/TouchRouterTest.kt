package com.iannox.kibo.keyboard

import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_POINTER_UP
import android.view.MotionEvent.ACTION_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar takes the first 100 px from the top, the keys what is below. */
class TouchRouterTest {

    /** [fingers] are those down, and [finger] the one [action] is about. */
    private data class Touch(val action: Int, val finger: Int, val y: Float, val fingers: Set<Int>)

    private object Touches : TouchEvents<Touch> {
        override fun action(event: Touch) = event.action
        override fun finger(event: Touch) = event.finger
        override fun x(event: Touch) = 0f
        override fun y(event: Touch) = event.y
        override fun fingers(event: Touch) = event.fingers.size
        override fun has(event: Touch, finger: Int) = finger in event.fingers
        override fun copy(event: Touch) = event.copy()
        override fun alone(event: Touch, finger: Int, action: Int) = Touch(action, finger, event.y, setOf(finger))
        override fun recycle(event: Touch) = Unit
    }

    private class FakeKeyboard : RoutedKeyboard<Touch> {
        val log = ArrayList<String>()
        override var coversKeys = false
        override var isUnsettled = false
        override val keysHeld get() = held.isNotEmpty()
        val held = HashSet<Int>()

        /** Whether the next finger finds a key held that brings another page. */
        var changesPage = false
        var clickPosted = false

        private fun name(event: Touch) = when (event.action) {
            ACTION_DOWN, ACTION_POINTER_DOWN -> "down"
            ACTION_UP, ACTION_POINTER_UP -> "up"
            ACTION_MOVE -> "move"
            else -> "cancel"
        } + " " + event.finger

        override fun isOnKeys(x: Float, y: Float) = y >= 100f
        override fun toViews(event: Touch) = log.add("bar ${name(event)}")
        override fun toKeys(event: Touch): Boolean {
            when (name(event).substringBefore(' ')) {
                "down" -> held += event.finger
                "up" -> held -= event.finger
                "cancel" -> held.clear()
            }
            return log.add("keys ${name(event)}")
        }
        override fun beforeNextKey() {
            if (changesPage) isUnsettled = true
        }
        override fun beforeBar() { log += "before bar" }
        override fun barTouched() { log += "bar touched" }
        override fun waitForClick() { clickPosted = true }
        override fun afterClick() { log += "clicked" }
    }

    private val keyboard = FakeKeyboard()
    private val router = TouchRouter(Touches, keyboard)
    private val down = LinkedHashSet<Int>()

    private fun land(finger: Int, y: Float) {
        down += finger
        router.onTouch(Touch(if (down.size == 1) ACTION_DOWN else ACTION_POINTER_DOWN, finger, y, down.toSet()))
    }

    private fun lift(finger: Int, y: Float) {
        router.onTouch(Touch(if (down.size == 1) ACTION_UP else ACTION_POINTER_UP, finger, y, down.toSet()))
        down -= finger
    }

    private fun move() = router.onTouch(Touch(ACTION_MOVE, down.first(), KEY, down.toSet()))

    /** Android runs the click it had posted. */
    private fun click() {
        assertTrue(keyboard.clickPosted)
        keyboard.clickPosted = false
        router.clicked()
    }

    private fun assertLog(vararg expected: String) {
        assertEquals(expected.toList(), keyboard.log)
        keyboard.log.clear()
    }

    @Test
    fun keysGetTheirFingersAtOnce() {
        land(0, KEY)
        land(1, KEY)
        move()
        lift(0, KEY)
        lift(1, KEY)
        assertLog("keys down 0", "keys down 1", "keys move 0", "keys up 0", "keys up 1")
        assertFalse(keyboard.clickPosted)
    }

    @Test
    fun aToolIsTouchedWhileALetterIsStillHeld() {
        land(0, KEY)
        land(1, BAR)
        assertLog("keys down 0", "before bar", "bar down 1", "bar touched")
        lift(1, BAR)
        assertLog("bar up 1")
        click()
        lift(0, KEY)
        assertLog("clicked", "keys up 0")
    }

    @Test
    fun aLetterIsTypedWhileAToolIsHeld() {
        land(0, BAR)
        land(1, KEY)
        lift(1, KEY)
        assertLog("before bar", "bar down 0", "bar touched", "keys down 1", "keys up 1")
        lift(0, BAR)
        assertLog("bar up 0")
    }

    @Test
    fun aKeyTouchedRightAfterAToolWaitsForItsClick() {
        land(0, BAR)
        lift(0, BAR)
        keyboard.log.clear()
        land(0, KEY)
        lift(0, KEY)
        assertLog()
        assertTrue(router.hasWaiting)
        click()
        assertLog("clicked", "keys down 0", "keys up 0")
        assertFalse(router.hasWaiting)
    }

    @Test
    fun aSecondFingerOnTheBarEndsTheFirstTapThere() {
        land(0, BAR)
        keyboard.log.clear()
        land(1, BAR)
        assertLog("bar up 0")
        click()
        assertLog("clicked", "before bar", "bar down 1", "bar touched")
        lift(0, BAR)
        // No longer anybody's: the keys never saw it land.
        assertLog("keys up 0")
        lift(1, BAR)
        assertLog("bar up 1")
    }

    @Test
    fun movesGoToBothWhenEachHasAFinger() {
        land(0, BAR)
        move()
        land(1, KEY)
        keyboard.log.clear()
        move()
        assertLog("keys move 0", "bar move 0")
    }

    @Test
    fun touchesWaitForTheKeysAboutToChange() {
        keyboard.isUnsettled = true
        land(0, KEY)
        lift(0, KEY)
        router.routeWaiting()
        assertLog()
        keyboard.isUnsettled = false
        router.routeWaiting()
        assertLog("keys down 0", "keys up 0")
    }

    @Test
    fun aFingerAimedAtThePageAHeldKeyBringsWaitsForIt() {
        keyboard.changesPage = true
        land(0, KEY)
        land(1, KEY)
        assertLog("keys down 0")
        keyboard.changesPage = false
        keyboard.isUnsettled = false
        router.routeWaiting()
        assertLog("keys down 1")
    }

    @Test
    fun waitingTouchesAreForgottenWithTheirField() {
        keyboard.isUnsettled = true
        land(0, KEY)
        router.forgetWaiting()
        keyboard.isUnsettled = false
        router.routeWaiting()
        assertLog()
    }

    @Test
    fun aPanelTakesEveryTouchAndIsWaitedFor() {
        keyboard.coversKeys = true
        land(0, KEY)
        lift(0, KEY)
        assertLog("bar down 0", "bar up 0")
        click()
        assertLog("clicked")
    }

    @Test
    fun aCancelledGestureEndsOnBothSides() {
        land(0, BAR)
        land(1, KEY)
        keyboard.log.clear()
        router.onTouch(Touch(ACTION_CANCEL, 0, BAR, down.toSet()))
        assertLog("keys cancel 0", "bar cancel 0")
        assertTrue(keyboard.clickPosted)
    }

    private companion object {
        const val BAR = 50f
        const val KEY = 300f
    }
}
