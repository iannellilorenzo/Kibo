package com.iannox.kibo.bar

import com.iannox.kibo.answers.Reminders.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderOfferTest {
    private val offer = ReminderOffer()
    private val timer = Reminder(seconds = 600)

    @Test
    fun oneHandedToTheClockIsNotOfferedAgainForTheSameText() {
        assertTrue(offer.ask(timer))
        assertFalse(offer.ask(timer))
        assertTrue(offer.handOver(timer))
        assertNull(offer.shown)
        assertFalse(offer.ask(timer))
        assertTrue("another one", offer.ask(Reminder(seconds = 300)))
    }

    @Test
    fun onceTheTextIsGoneItMayBeAskedForAnew() {
        offer.ask(timer)
        offer.handOver(timer)
        offer.ask(null)
        assertTrue(offer.ask(timer))
        assertEquals(timer, offer.shown)
    }

    @Test
    fun aFieldStartedOverByTheClockDoesNotBringItBack() {
        offer.ask(timer)
        offer.ask(null)
        assertFalse(offer.handOver(timer))
        assertFalse(offer.ask(timer))
        assertNull(offer.shown)
    }
}
