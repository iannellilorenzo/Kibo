package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionTrustTest {
    private val trust = CorrectionTrust()

    private fun writeAndUndo(word: String) {
        trust.onWritten(word)
        trust.onUndone(word)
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
        assertEquals(trust.entries, CorrectionTrust(trust.entries).entries)
    }
}
