package com.iannox.kibo.keyboard

import android.view.MotionEvent

/** What [TouchRouter] reads of a touch and makes of it; host tests have no MotionEvent to give it. */
internal interface TouchEvents<E> {
    fun action(event: E): Int

    /** The finger [action] is about. */
    fun finger(event: E): Int
    fun x(event: E): Float
    fun y(event: E): Float
    fun fingers(event: E): Int
    fun has(event: E, finger: Int): Boolean

    /** The event kept for later: Android takes back its own. */
    fun copy(event: E): E

    /** The same moment for [finger] as if it were the only one down, doing [action]. */
    fun alone(event: E, finger: Int, action: Int): E
    fun recycle(event: E)
}

/** The keyboard as its touches are sorted out. */
internal interface RoutedKeyboard<E> {
    /** A panel is in the keys' place. */
    val coversKeys: Boolean

    /** The keys are about to change, or what was written before them is not there yet. */
    val isUnsettled: Boolean
    val keysHeld: Boolean
    fun isOnKeys(x: Float, y: Float): Boolean

    /** To whichever view is under the finger. */
    fun toViews(event: E): Boolean
    fun toKeys(event: E): Boolean

    /** A finger is about to land on the keys, over others. */
    fun beforeNextKey()

    /** A finger is about to land on a tool or a suggestion. */
    fun beforeBar()

    /** It did, and what is under it knows. */
    fun barTouched()

    /** Calls [TouchRouter.clicked] once the click Android posts to the view just touched has run. */
    fun waitForClick()
    fun afterClick()
}

/**
 * Sends each finger where it landed: to the keys, or to the bar above and beside them. Android
 * gives a whole gesture to whoever took its first finger, so a tool touched before the last
 * letter's finger lifted was lost, and a letter over a held tool too.
 */
internal class TouchRouter<E : Any>(private val events: TouchEvents<E>, private val keyboard: RoutedKeyboard<E>) {
    /** The finger on the bar or beside the keys, -1 with none there. */
    private var barFinger = -1

    /**
     * What is touched too early to be told apart waits here. Android posts the click of a view, so
     * a key touched right after a tool could act before it; until rebuilt keys are laid out, a
     * touch would find those of the page before; and a swipe still to be read is written first.
     */
    private val waiting = ArrayDeque<E>()
    private var tapEnding = false

    private fun mustWait() = tapEnding || keyboard.isUnsettled

    fun onTouch(event: E): Boolean {
        if (waiting.isEmpty() && !mustWait()) return route(event)
        waiting.addLast(events.copy(event))
        routeWaiting()
        return true
    }

    val hasWaiting get() = waiting.isNotEmpty()

    fun forgetWaiting() = waiting.clear()

    /** To be called whenever [RoutedKeyboard.isUnsettled] may no longer be. */
    fun routeWaiting() {
        while (!mustWait()) {
            val next = waiting.removeFirstOrNull() ?: break
            route(next)
            events.recycle(next)
        }
    }

    /** What was touched on the bar or a panel has acted. */
    fun clicked() {
        tapEnding = false
        keyboard.afterClick()
        routeWaiting()
    }

    private fun waitForClick() {
        tapEnding = true
        keyboard.waitForClick()
    }

    private fun route(event: E): Boolean {
        val action = events.action(event)
        if (keyboard.coversKeys) {
            val handled = keyboard.toViews(event)
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) waitForClick()
            return handled
        }
        if (action == MotionEvent.ACTION_DOWN) barFinger = -1
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (!keyboard.isOnKeys(events.x(event), events.y(event))) return landOnBar(event)
            if (keyboard.keysHeld) {
                keyboard.beforeNextKey()
                if (mustWait()) return waitFirst(event)
            }
        }
        if (!events.has(event, barFinger)) return keyboard.toKeys(event)
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_CANCEL) {
            if (events.fingers(event) > 1) keyboard.toKeys(event)
            return sendToBar(event, action)
        }
        if (events.finger(event) != barFinger) return keyboard.toKeys(event)
        return liftFromBar(event)
    }

    private fun landOnBar(event: E): Boolean {
        if (barFinger != -1) {
            // One tap at a time there: the first ends, and this one comes after its click.
            liftFromBar(event)
            return waitFirst(event)
        }
        keyboard.beforeBar()
        barFinger = events.finger(event)
        return sendToBar(event, MotionEvent.ACTION_DOWN).also { keyboard.barTouched() }
    }

    private fun waitFirst(event: E): Boolean {
        waiting.addFirst(events.copy(event))
        return true
    }

    private fun liftFromBar(event: E) = sendToBar(event, MotionEvent.ACTION_UP).also { barFinger = -1 }

    private fun sendToBar(event: E, action: Int): Boolean {
        val handled = if (events.fingers(event) == 1) keyboard.toViews(event) else sendAlone(event, action)
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) waitForClick()
        return handled
    }

    private fun sendAlone(event: E, action: Int): Boolean {
        val alone = events.alone(event, barFinger, action)
        return keyboard.toViews(alone).also { events.recycle(alone) }
    }
}

internal class MotionEvents : TouchEvents<MotionEvent> {
    private val properties = arrayOf(MotionEvent.PointerProperties())
    private val coords = arrayOf(MotionEvent.PointerCoords())

    override fun action(event: MotionEvent) = event.actionMasked
    override fun finger(event: MotionEvent) = event.getPointerId(event.actionIndex)
    override fun x(event: MotionEvent) = event.getX(event.actionIndex)
    override fun y(event: MotionEvent) = event.getY(event.actionIndex)
    override fun fingers(event: MotionEvent) = event.pointerCount
    override fun has(event: MotionEvent, finger: Int) = event.findPointerIndex(finger) != -1
    override fun copy(event: MotionEvent): MotionEvent = MotionEvent.obtain(event)

    override fun alone(event: MotionEvent, finger: Int, action: Int): MotionEvent {
        val index = event.findPointerIndex(finger)
        event.getPointerProperties(index, properties[0])
        event.getPointerCoords(index, coords[0])
        return MotionEvent.obtain(
            event.downTime, event.eventTime, action, 1, properties, coords, event.metaState,
            event.buttonState, event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags
        )
    }

    override fun recycle(event: MotionEvent) = event.recycle()
}
