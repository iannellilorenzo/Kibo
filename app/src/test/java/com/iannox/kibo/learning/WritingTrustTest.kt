package com.iannox.kibo.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingTrustTest {
    private val trust = WritingTrust()

    private fun writeAndUndo(word: String): Boolean {
        trust.onWritten(word)
        return trust.onUndone(word)
    }

    @Test
    fun oneUndoIsForgivenAndTwoInARowAreNot() {
        writeAndUndo("casa")
        assertTrue(trust.mayWrite("casa"))
        writeAndUndo("casa")
        assertFalse(trust.mayWrite("casa"))
        assertTrue(trust.mayWrite("cosa"))
    }

    @Test
    fun onlyTheUndoThatHoldsAWordBackSaysSo() {
        assertFalse(writeAndUndo("casa"))
        assertTrue(writeAndUndo("casa"))
        assertFalse("already held", trust.onUndone("casa"))
    }

    @Test
    fun correctionsThatAreKeptMakeUpForOldUndos() {
        writeAndUndo("casa")
        repeat(2) { assertTrue(trust.onWritten("casa")) }
        assertTrue(trust.entries.isEmpty())
        assertFalse("nothing left to save", trust.onWritten("casa"))
        writeAndUndo("casa")
        assertTrue(trust.mayWrite("casa"))
    }

    @Test
    fun pickingAWordLetsItBeWrittenAgain() {
        repeat(5) { trust.onUndone("casa") }
        assertFalse(trust.mayWrite("casa"))
        trust.onWritten("casa")
        assertTrue(trust.mayWrite("casa"))
        writeAndUndo("casa")
        assertFalse("on probation until kept", trust.mayWrite("casa"))
    }

    @Test
    fun theOldestUndosAreForgottenFirst() {
        for (i in 0..200) trust.onUndone("word$i")
        assertEquals(200, trust.entries.size)
        assertFalse("word0" in trust.entries)
        assertEquals(trust.entries, WritingTrust(trust.entries).entries)
    }

    @Test
    fun doubtsFromAnotherPhoneAddToTheOnesHere() {
        repeat(2) { writeAndUndo("casa") }
        trust.onUndone("cosa")
        val merged = WritingTrust(trust.entries)
        repeat(2) { merged.merge(mapOf("caso" to 3, "cosa" to 3, "case" to 900, "cose" to -4)) }
        assertEquals(listOf("caso", "case", "casa", "cosa"), merged.held)
        assertTrue(merged.mayWrite("cose"))
        merged.onWritten("case")
        assertTrue("no more doubt than an undo gives", merged.mayWrite("case"))
    }

    @Test
    fun heldWordsCanBeLetGo() {
        for (word in listOf("casa", "cosa", "caso")) writeAndUndo(word)
        for (word in listOf("cosa", "casa")) writeAndUndo(word)
        assertEquals(listOf("cosa", "casa"), trust.held)
        trust.forget { it == "cosa" }
        assertEquals(listOf("casa"), trust.held)
        assertTrue(trust.mayWrite("cosa"))
    }
}
