package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftSpacesTest {
    private var clock = 0L
    private val spaces = SoftSpaces { clock }

    /** The next key arrives [afterMs] later. */
    private fun nextKey(afterMs: Long = 100) {
        clock += afterMs
        spaces.keyPressed()
    }

    @Test
    fun aQuickSecondSpaceEndsTheSentence() {
        val field = FakeTextField("ciao |")
        spaces.typed("ciao")
        nextKey()
        assertTrue(spaces.period(field, enabled = true))
        assertEquals("ciao. |", field.toString())
    }

    @Test
    fun aSlowSecondSpaceOrTheSettingOffLeavesTheSpace() {
        val field = FakeTextField("ciao |")
        spaces.typed("ciao")
        nextKey(afterMs = 1_000)
        assertFalse(spaces.period(field, enabled = true))
        spaces.typed("ciao")
        nextKey()
        assertFalse(spaces.period(field, enabled = false))
        assertEquals("ciao |", field.toString())
    }

    @Test
    fun noPeriodAfterPunctuation() {
        val field = FakeTextField(":) |")
        spaces.typed(":)")
        nextKey()
        assertFalse(spaces.period(field, enabled = true))
    }

    @Test
    fun spaceAfterAnInsertedSpaceConfirmsItAndASecondEndsTheSentence() {
        val field = FakeTextField("ciao |")
        spaces.inserted("ciao")
        nextKey()
        assertTrue(spaces.confirm(field))
        assertEquals("ciao |", field.toString())
        nextKey()
        assertTrue(spaces.period(field, enabled = true))
        assertEquals("ciao. |", field.toString())
    }

    @Test
    fun aTypedSpaceIsNotConfirmedButDoubled() {
        val field = FakeTextField("ciao |")
        spaces.typed("ciao")
        nextKey()
        assertFalse(spaces.confirm(field))
    }

    @Test
    fun punctuationMovesInFrontOfTheSpace() {
        val field = FakeTextField("ciao |")
        spaces.typed("ciao")
        nextKey()
        assertTrue(spaces.punctuate(field, '!'))
        assertEquals("ciao! |", field.toString())
        nextKey()
        assertTrue(spaces.punctuate(field, '?'))
        assertEquals("ciao!? |", field.toString())
    }

    @Test
    fun aSmileyKeepsTheSpaceTheUserTyped() {
        val field = FakeTextField("ciao |")
        spaces.typed("ciao")
        nextKey()
        assertFalse(spaces.punctuate(field, ':'))
        spaces.inserted("ciao")
        nextKey()
        assertTrue(spaces.punctuate(field, ')'))
        assertEquals("ciao) |", field.toString())
    }

    @Test
    fun aColonAfterAnEmojiAsksForAnother() {
        val field = FakeTextField("ciao ❤️ |")
        spaces.inserted("❤️")
        nextKey()
        assertFalse(spaces.punctuate(field, ':'))
        spaces.inserted("❤️")
        nextKey()
        assertTrue(spaces.punctuate(field, '!'))
        assertEquals("ciao ❤️! |", field.toString())
    }

    @Test
    fun aCursorJumpOrAnotherKeyEndsTheSoftSpace() {
        val field = FakeTextField("ciao |")
        spaces.typed("ciao")
        field.setSelection(2, 2)
        nextKey()
        assertFalse(spaces.punctuate(field, ','))

        field.setSelection(5, 5)
        spaces.typed("ciao")
        nextKey()
        nextKey()
        assertFalse(spaces.punctuate(field, ','))
    }

    @Test
    fun theWordATypedSpaceFollowsIsReadFromTheField() {
        val field = FakeTextField("vai su kibo.it |")
        spaces.typed(field)
        nextKey()
        assertTrue(spaces.punctuate(field, '!'))
        assertEquals("vai su kibo.it! |", field.toString())

        val doubled = FakeTextField("ciao  |")
        spaces.typed(doubled)
        nextKey()
        assertFalse(spaces.period(doubled, enabled = true))
    }

    @Test
    fun aSpaceTypedAsTheFieldStartsOverIsLookedUpLater() {
        val silent = object : InputConnection by FakeTextField("|") {
            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = null
        }
        spaces.typed(silent)
        nextKey()
        val field = FakeTextField("ciao |")
        assertTrue(spaces.punctuate(field, ','))
        assertEquals("ciao, |", field.toString())
    }
}
