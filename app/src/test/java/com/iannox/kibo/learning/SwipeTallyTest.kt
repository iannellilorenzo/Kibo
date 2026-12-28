package com.iannox.kibo.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeTallyTest {
    private val misread = GlideTuner.Misread(wrong = 2, checked = 2, topAs = "sale", topAsCount = 2)
    private val tally = SwipeTally(
        listOf(LearnedVocabulary.Entry("sole", 2), LearnedVocabulary.Entry("mare", 1)), mapOf("sole" to misread)
    )

    private fun SwipeTally.uses() = counts.associate { it.word to it.uses }

    @Test
    fun aSwipeMovedToAnotherWordLeavesTheFirst() {
        val moved = tally.counting("sole", false to "sale", -1).counting("sale", true to "sale", +1)
        assertEquals(mapOf("sole" to 1, "mare" to 1, "sale" to 1), moved.uses())
        assertEquals(1, moved.misreads!!.getValue("sole").wrong)
        assertEquals(0, moved.misreads.getValue("sale").wrong)
    }

    @Test
    fun aWordWithNoSwipesLeftGoes() {
        assertEquals(mapOf("sole" to 2), tally.counting("mare", null, -1).uses())
        assertEquals("nothing to take away", tally.uses(), tally.counting("lago", null, -1).uses())
    }

    @Test
    fun aSwipeReadRightLeavesTheMisreadOnes() {
        val more = tally.counting("sole", true to "sole", +1).misreads!!.getValue("sole")
        assertEquals(2, more.wrong)
        assertEquals(3, more.checked)
        assertFalse(more.allAsOneWord)
    }

    @Test
    fun movingBackAndForthChangesNothing() {
        val back = tally.counting("sole", false to "sale", -1).counting("sole", false to "sale", +1)
        assertEquals(tally.uses(), back.uses())
        assertEquals(misread.topAsCount, back.misreads!!.getValue("sole").topAsCount)
        assertEquals(1, back.misreadWords)
    }

    @Test
    fun beforeTheCheckNothingIsMisread() {
        val unchecked = SwipeTally(tally.counts)
        assertEquals(0, unchecked.misreadWords)
        assertNull(unchecked.counting("sole", false to "sale", +1).misreads)
        assertNull(unchecked.without("sole").misreads)
    }

    @Test
    fun aDeletedWordIsNoLongerCounted() {
        assertEquals(mapOf("mare" to 1), tally.without("sole").uses())
        assertEquals(0, tally.without("sole").misreadWords)
    }
}
