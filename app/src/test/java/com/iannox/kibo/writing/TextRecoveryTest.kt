package com.iannox.kibo.writing

import com.iannox.kibo.ui.Timer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextRecoveryTest {
    private var now = 0L
    private var expiry: Runnable? = null
    private var expiresAt = 0L
    private var expired = 0
    private val timer = object : Timer {
        override fun start(task: Runnable, delayMs: Long) {
            expiry = task
            expiresAt = now + delayMs
        }

        override fun cancel(task: Runnable) {
            expiry = null
        }
    }
    private val recovery = TextRecovery(timer, { now }) { expired++ }
    private val body = FieldKey("com.mail", 7, 1, "Message")
    private val title = body.copy(hint = "Title")
    private val text = "A long message, written with care"

    @Test
    fun whatAFieldWasLeftWithIsOffered() {
        recovery.onWritten(body, "A long mess")
        recovery.onWritten(body, text)
        assertEquals(text, recovery.lostBy(body))
        assertNull("another field", recovery.lostBy(title))
        assertNull("another app", recovery.lostBy(body.copy(app = "com.chat")))
    }

    @Test
    fun aFewLettersAreNotWorthOffering() {
        recovery.onWritten(body, "On my way")
        assertNull(recovery.lostBy(body))
        recovery.onEmptied(body)
        assertEquals("On my way", recovery.emptiedFrom(body))
    }

    @Test
    fun aTextThatWasSentComesBackOnlyWhenAskedFor() {
        recovery.onWritten(body, text)
        recovery.onEmptied(body)
        assertNull(recovery.lostBy(body))
        assertEquals(text, recovery.emptiedFrom(body))
        assertFalse(recovery.follows(body))
        recovery.onEmptied(body)
        assertEquals("told twice", text, recovery.emptiedFrom(body))
    }

    @Test
    fun theNextTextTakesItsPlace() {
        recovery.onWritten(body, text)
        recovery.onEmptied(body)
        recovery.onWritten(body, "Next")
        assertNull(recovery.emptiedFrom(body))
        assertTrue(recovery.follows(body))
    }

    @Test
    fun whatTheUserDeletedIsForgotten() {
        recovery.onWritten(body, text)
        recovery.forget(body)
        recovery.onEmptied(body)
        assertNull(recovery.lostBy(body))
        assertNull(recovery.emptiedFrom(body))
    }

    @Test
    fun nothingIsKeptPastTenMinutes() {
        recovery.onWritten(body, text)
        now = TextRecovery.KEPT_MS - 1
        assertEquals(text, recovery.lostBy(body))
        now++
        assertNull(recovery.lostBy(body))
        assertFalse(recovery.follows(body))
        expiry!!.run()
        assertEquals("the offer goes too", 1, expired)
    }

    @Test
    fun writingOnInAFieldDoesNotKeepAnotherForLonger() {
        recovery.onWritten(title, text)
        now = TextRecovery.KEPT_MS / 2
        recovery.onWritten(body, text)
        assertEquals(TextRecovery.KEPT_MS, expiresAt)
        now = expiresAt
        expiry!!.run()
        assertNull(recovery.lostBy(title))
        assertEquals(text, recovery.lostBy(body))
        assertEquals("the next to go", TextRecovery.KEPT_MS * 3 / 2, expiresAt)
    }
}
