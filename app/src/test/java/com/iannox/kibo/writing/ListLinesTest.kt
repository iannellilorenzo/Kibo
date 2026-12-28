package com.iannox.kibo.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListLinesTest {
    private val lists = ListLines()

    private fun next(line: String, withNumbers: Boolean = true) = ListLines.itemIn(line, withNumbers)?.next

    @Test
    fun knowsTheNextMark() {
        assertEquals("- ", next("- latte"))
        assertEquals("  • ", next("  • latte"))
        assertEquals("3. ", next("2. uova"))
        assertEquals("10) ", next("9) uova"))
        assertEquals("c) ", next("b) uova"))
        assertEquals("- [ ] ", next("- [x] fatto"))
        for (line in listOf("latte", "-5 gradi", "-- a", "3.5 kg", "2026. Un anno", "1.latte", "**forte**", "")) assertNull(line, next(line))
        assertNull(next("1. latte", withNumbers = false))
        assertEquals("- ", next("- latte", withNumbers = false))
    }

    /** The app starts the new line after Enter was sent to it. */
    private fun enter(field: FakeTextField) {
        if (lists.enter(field, withNumbers = true)) return
        field.commitText("\n", 1)
        lists.follow(field)
    }

    @Test
    fun aNewLineGetsItsMark() {
        val field = FakeTextField("spesa\n1. latte|")
        enter(field)
        assertEquals("spesa\n1. latte\n2. |", field.toString())
    }

    @Test
    fun enterOnAnEmptyItemEndsTheList() {
        val field = FakeTextField("- latte\n- |")
        enter(field)
        assertEquals("- latte\n|", field.toString())
        enter(field)
        assertEquals("- latte\n\n|", field.toString())
    }

    @Test
    fun anItemCanBeSplit() {
        val field = FakeTextField("- latte| uova")
        enter(field)
        assertEquals("- latte\n- | uova", field.toString())
    }

    @Test
    fun anAppWithListsOfItsOwnWritesTheMark() {
        val field = FakeTextField("- latte|")
        lists.enter(field, withNumbers = true)
        field.commitText("\n- ", 1)
        lists.follow(field)
        assertEquals("- latte\n- |", field.toString())
    }

    @Test
    fun backspaceTakesTheMarkBackOnlyRightAfterIt() {
        val field = FakeTextField("- latte|")
        enter(field)
        lists.keyPressed(field)
        assertTrue(lists.takeBack(field))
        assertEquals("- latte\n|", field.toString())

        val other = FakeTextField("- latte|")
        enter(other)
        lists.keyPressed(other)
        lists.keyPressed(other)
        assertFalse(lists.takeBack(other))
    }

    @Test
    fun aFastKeyFindsTheMarkWritten() {
        val field = FakeTextField("- latte|")
        lists.enter(field, withNumbers = true)
        field.commitText("\n", 1)
        lists.keyPressed(field)
        assertEquals("- latte\n- |", field.toString())
    }

    @Test
    fun itemsStartAlike() {
        for ((line, isCapital) in listOf("1. latte|" to false, "1. Latte|" to true, "1. 12|" to null)) {
            val field = FakeTextField(line)
            enter(field)
            assertEquals(line, isCapital, lists.startsWithCapital(field))
        }
    }
}
