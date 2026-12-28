package com.iannox.kibo.writing

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldStartTest {
    private val starts = FieldStarts()

    private fun info(id: Int = 1, type: Int = 1, app: String = "chat") = EditorInfo().apply {
        packageName = app
        fieldId = id
        inputType = type
    }

    @Test
    fun theFirstFieldIsNew() {
        val start = starts.next(info(), "", restarting = false)
        assertFalse(start.sameField)
        assertFalse(start.sameText)
        assertFalse(start.silent)
    }

    @Test
    fun aFieldThatStartsOverWithItsTextGoesOn() {
        starts.next(info(), "", restarting = false)
        val start = starts.next(info(), "a", restarting = true)
        assertTrue(start.unchanged)
        assertTrue(start.goesOn)
    }

    @Test
    fun theSameFieldOpenedAgainKeepsItsTextButStartsAnew() {
        starts.next(info(), "", restarting = false)
        val start = starts.next(info(), "a", restarting = false)
        assertTrue(start.sameText)
        assertFalse(start.goesOn)
    }

    @Test
    fun anEmptiedFieldIsANewText() {
        starts.next(info(), "a", restarting = false)
        val start = starts.next(info(), "", restarting = true)
        assertTrue(start.unchanged)
        assertFalse(start.sameText)
        assertFalse(start.goesOn)
    }

    @Test
    fun aFieldThatDoesNotAnswerIsSilentOnlyIfItIsTheSame() {
        assertFalse(starts.next(info(), null, restarting = false).silent)
        val start = starts.next(info(), null, restarting = true)
        assertTrue(start.silent)
        assertFalse(start.goesOn)
    }

    @Test
    fun anotherKindOfTextOrFieldIsAnother() {
        starts.next(info(), "a", restarting = false)
        val retyped = starts.next(info(type = 2), "a", restarting = true)
        assertTrue(retyped.sameField)
        assertFalse(retyped.unchanged)
        assertFalse(starts.next(info(id = 2, type = 2), "a", restarting = true).sameField)
        assertFalse(starts.next(info(id = 2, type = 2, app = "mail"), "a", restarting = true).sameField)
    }

    @Test
    fun aKeyboardBuiltAnewSetsUpItsFieldAnew() {
        starts.next(info(), "a", restarting = false)
        starts.forgetType()
        val start = starts.next(info(), "a", restarting = true)
        assertTrue(start.sameField)
        assertFalse(start.goesOn)
    }
}
