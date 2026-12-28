package com.iannox.kibo.writing

import com.iannox.kibo.ui.FakeTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LostTextTest {
    private val clock = FakeTimer()
    private var field: FakeTextField? = FakeTextField()
    private var isTextOurs = false
    private var offered: String? = null
    private val lost = LostText(clock, { clock.now }, { field }, { isTextOurs }) { offered = it }
    private val key = FieldKey("chat", 1, 0, null)

    private fun open(text: String = "|", key: FieldKey? = this.key) {
        field = FakeTextField(text)
        isTextOurs = false
        lost.startField(key)
        lost.offerIfEmpty()
    }

    private fun write(text: String) {
        field = FakeTextField("$text|")
        isTextOurs = true
        lost.onTextChanged(readNow = false)
    }

    @Test
    fun aTextLeftInAFieldIsOfferedWhereItOpensEmpty() {
        open()
        write(MESSAGE)
        clock.pass(500)
        lost.endField()
        open()
        assertEquals(MESSAGE, offered)
    }

    @Test
    fun closingReadsWhatWasNotReadYet() {
        open()
        write(MESSAGE)
        lost.endField()
        open()
        assertEquals(MESSAGE, offered)
    }

    @Test
    fun aFieldThatKeptItsTextIsOfferedNothing() {
        open()
        write(MESSAGE)
        lost.endField()
        open("$MESSAGE|")
        assertNull(offered)
    }

    @Test
    fun writingAgainTakesTheOfferAway() {
        open()
        write(MESSAGE)
        lost.endField()
        open()
        write("no")
        clock.pass(500)
        assertNull(offered)
    }

    @Test
    fun aTextTheAppEmptiedComesBackOnlyWithUndo() {
        open()
        write(MESSAGE)
        clock.pass(500)
        field = FakeTextField()
        isTextOurs = false
        lost.onTextChanged(readNow = true)
        lost.offerIfEmpty()
        assertNull(offered)
        val now = field!!
        assertTrue(lost.putBackEmptied(now))
        assertEquals("$MESSAGE|", now.toString())
        assertFalse(lost.putBackEmptied(now))
    }

    @Test
    fun aTextTheUserDeletedIsForgotten() {
        open()
        write(MESSAGE)
        clock.pass(500)
        write("")
        lost.onTextChanged(readNow = true)
        assertFalse(lost.putBackEmptied(field!!))
        lost.endField()
        open()
        assertNull(offered)
    }

    @Test
    fun aSilentFieldLosesNothing() {
        open()
        write(MESSAGE)
        clock.pass(500)
        field = null
        lost.onTextChanged(readNow = true)
        lost.endField()
        open()
        assertEquals(MESSAGE, offered)
    }

    @Test
    fun nothingIsKeptOfAFieldNotToBeFollowed() {
        open(key = null)
        write(MESSAGE)
        clock.pass(500)
        lost.endField()
        open()
        assertNull(offered)
    }

    @Test
    fun forgettingTakesAwayTheOfferAndWhatIsWrittenAfter() {
        open()
        write(MESSAGE)
        lost.endField()
        open()
        lost.forget()
        assertNull(offered)
        write(MESSAGE)
        clock.pass(500)
        lost.endField()
        open()
        assertNull(offered)
    }

    @Test
    fun anOfferGoesWithItsTime() {
        open()
        write(MESSAGE)
        lost.endField()
        open()
        clock.pass(TextRecovery.KEPT_MS)
        assertNull(offered)
    }

    @Test
    fun startingTellsWhetherTheFieldIsTheSame() {
        assertFalse(lost.startField(key))
        assertTrue(lost.startField(key.copy()))
        assertFalse(lost.startField(key.copy(hint = "Search")))
    }

    private companion object {
        const val MESSAGE = "See you at the station at eight"
    }
}
