package com.iannox.kibo.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSyncTest {

    @Test
    fun aTextIsFoundWhereverTheClipHoldsIt() {
        assertEquals("one", ClipboardSync.join(listOf("one")))
        assertEquals("second", ClipboardSync.join(listOf("", null, "second")))
        assertEquals("one\ntwo", ClipboardSync.join(listOf("one", "two")))
        assertNull(ClipboardSync.join(listOf(" ", null, "\u0000")))
        assertNull(ClipboardSync.join(emptyList()))
    }

    @Test
    fun aCopiedPictureIsReadAsOne() {
        assertTrue(ClipboardSync.isPicture("content", describedAsImage = true, hasText = false))
        assertTrue(ClipboardSync.isPicture("content", describedAsImage = true, hasText = true))
        assertTrue(ClipboardSync.isPicture("file", describedAsImage = false, hasText = false))
    }

    @Test
    fun aLinkIsTextHoweverItWasCopied() {
        assertFalse(ClipboardSync.isPicture("https", describedAsImage = false, hasText = false))
        assertFalse(ClipboardSync.isPicture("mailto", describedAsImage = false, hasText = false))
        assertFalse(ClipboardSync.isPicture("https", describedAsImage = true, hasText = false))
        assertFalse(ClipboardSync.isPicture("content", describedAsImage = false, hasText = true))
        assertFalse(ClipboardSync.isPicture(null, describedAsImage = false, hasText = true))
    }

    /** Android lets the app read a pasted image only if this method still returns its own connection. */
    @Test
    fun theServiceLeavesAndroidItsOwnConnection() {
        val methods = Class.forName("com.iannox.kibo.KiboImeService", false, javaClass.classLoader).declaredMethods
        assertEquals(emptyList<String>(), methods.map { it.name }.filter { it == "getCurrentInputConnection" })
    }
}
