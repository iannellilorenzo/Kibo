package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import com.iannox.kibo.ui.Timer

/**
 * Keeps what is written while an app starts its field over, which some do at every letter. Until
 * the new [connection] comes, some 50 ms later, the old one takes edits and loses them, and has no
 * text to tell.
 */
internal class FieldRestart(private val timer: Timer, private val connection: () -> InputConnection?) {
    /** The field started over before, so it may at any edit. */
    var expected = false
        private set

    private var lastToAnswer: InputConnection? = null
    private val waiting = ArrayDeque<() -> Unit>()

    // The app may have died, or be stuck: writing may still work, waiting on will not.
    private val giveUp = Runnable {
        while (true) (waiting.removeFirstOrNull() ?: break)()
    }

    /** Whether the connection went silent. One that never told its text, as in some games, is no sign of it. */
    fun isUnderWay(): Boolean {
        val current = connection() ?: return false
        if (current.getTextBeforeCursor(1, 0) == null) return current === lastToAnswer
        lastToAnswer = current
        return false
    }

    /** Runs [edit] now, or in its turn once the field is back. */
    fun write(edit: () -> Unit) {
        if (waiting.isEmpty() && !isUnderWay()) {
            edit()
            return
        }
        if (waiting.isEmpty()) timer.start(giveUp, MAX_WAIT_MS)
        waiting.addLast(edit)
    }

    /** The field is back. What is written now may start it over again, and the rest waits on. */
    fun finished() {
        expected = true
        timer.cancel(giveUp)
        while (waiting.isNotEmpty()) {
            if (isUnderWay()) {
                timer.start(giveUp, MAX_WAIT_MS)
                return
            }
            waiting.removeFirst().invoke()
        }
    }

    /** Another field took its place. */
    fun drop() {
        expected = false
        timer.cancel(giveUp)
        waiting.clear()
    }

    private companion object {
        const val MAX_WAIT_MS = 300L
    }
}
