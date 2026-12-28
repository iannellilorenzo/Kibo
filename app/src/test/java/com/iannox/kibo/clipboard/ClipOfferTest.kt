package com.iannox.kibo.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipOfferTest {
    private val offer = ClipOffer()

    private fun saved(vararg texts: String) = texts.map { ClipboardHistory.Entry(1, it, pinned = false, createdAtMs = 0) }
    private fun offered(now: Long, vararg history: String) = offer.current(saved(*history), now)?.text

    @Test
    fun aCopyIsOfferedForTwoMinutes() {
        offer.onCopied("482913", 1_000)
        assertEquals("482913", offered(1_000, "482913", "older"))
        assertEquals("482913", offered(120_999, "482913"))
        assertNull(offered(121_000, "482913"))
    }

    @Test
    fun onceSeenLateItIsNoLongerOffered() {
        offer.onCopied("copied before the keyboard started", 0)
        assertNull(offered(600_000, "copied before the keyboard started"))
    }

    @Test
    fun pastingItEndsTheOfferUntilTheNextCopy() {
        offer.onCopied("ciao", 0)
        offer.onPasted("something else")
        assertEquals("ciao", offered(10, "ciao"))
        offer.onPasted("ciao")
        assertNull(offered(20, "ciao"))
        offer.onCopied("ciao", 30)
        assertEquals("ciao", offered(40, "ciao"))
    }

    @Test
    fun whatTheHistoryDoesNotKeepIsNotOffered() {
        offer.onCopied("deleted", 0)
        assertNull(offered(10, "another"))
        assertNull("nor offered again if it comes back", offered(20, "deleted"))
    }

    @Test
    fun theCodeOfAPictureIsOfferedWhileThePictureIsThere() {
        val picture = ClipboardHistory.Entry(1, "", "clip_1.png", pinned = false, createdAtMs = 0, code = "https://example.org")
        offer.onCopied("https://example.org", 0)
        assertEquals("https://example.org", offer.current(listOf(picture), 10)?.text)
        assertNull(offer.current(listOf(picture.copy(code = null)), 20))
    }
}
