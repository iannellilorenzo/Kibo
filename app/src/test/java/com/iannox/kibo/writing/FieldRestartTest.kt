package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import com.iannox.kibo.ui.Timer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldRestartTest {

    private class Connection(var answers: Boolean = true) : InputConnection by FakeTextField("a|") {
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = if (answers) "a" else null
    }

    private val timer = object : Timer {
        var due: Runnable? = null
        override fun start(task: Runnable, delayMs: Long) { due = task }
        override fun cancel(task: Runnable) { due = null }
    }

    private var connection = Connection()
    private val restart = FieldRestart(timer) { connection }
    private val written = StringBuilder()

    private fun write(text: String) = restart.write { written.append(text) }

    private fun goSilent() {
        assertFalse(restart.isUnderWay())
        connection.answers = false
    }

    @Test
    fun writesAtOnceWhileTheFieldAnswers() {
        write("a")
        assertEquals("a", written.toString())
        assertEquals(null, timer.due)
    }

    @Test
    fun whatIsWrittenMeanwhileComesInOrderOnceTheFieldIsBack() {
        goSilent()
        write("a")
        write("b")
        assertEquals("", written.toString())
        connection = Connection()
        write("c")
        assertEquals("still behind the others", "", written.toString())
        restart.finished()
        assertEquals("abc", written.toString())
        assertEquals(null, timer.due)
    }

    @Test
    fun aLetterThatStartsTheFieldOverAgainLeavesTheRestWaiting() {
        goSilent()
        restart.write {
            written.append("a")
            connection.answers = false
        }
        write("b")
        connection = Connection()
        restart.finished()
        assertEquals("a", written.toString())
        connection = Connection()
        restart.finished()
        assertEquals("ab", written.toString())
    }

    @Test
    fun aFieldThatNeverTellsItsTextIsWrittenAtOnce() {
        connection = Connection(answers = false)
        write("a")
        assertEquals("a", written.toString())
    }

    @Test
    fun itDoesNotWaitForeverNorWriteInAnotherField() {
        goSilent()
        write("a")
        timer.due!!.run()
        assertEquals("a", written.toString())
        write("b")
        restart.drop()
        restart.finished()
        assertEquals("a", written.toString())
        assertTrue(timer.due == null)
    }

    @Test
    fun onlyAFieldThatStartedOverIsExpectedToDoItAgain() {
        assertFalse(restart.expected)
        restart.finished()
        assertTrue(restart.expected)
        restart.drop()
        assertFalse(restart.expected)
    }
}
