package com.iannox.kibo.learning

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.learning.WritingStats.Stat
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class WritingStatsTest {
    private lateinit var context: FakeContext

    @Before
    fun setUp() {
        context = FakeContext(File("unused"))
        WritingStats.clear(context)
    }

    private fun write(day: Int, words: Int) = WritingStats.count(context, Stat.WORDS, words, day)
    private fun words(days: Int?, day: Int) = WritingStats.of(context, days, day)[Stat.WORDS]

    @Test
    fun eachPeriodAddsUpItsDays() {
        write(100, 5)
        write(103, 7)
        write(106, 1)
        assertEquals(1, words(1, 106))
        assertEquals(13, words(7, 106))
        assertEquals(8, words(7, 107))
        assertEquals(13, words(null, 107))
        assertEquals(LocalDate.ofEpochDay(100), WritingStats.since(context))
    }

    @Test
    fun oldDaysAreForgottenButStayInTheTotal() {
        write(100, 5)
        write(200, 2)
        assertEquals(2, words(30, 200))
        assertEquals(7, words(null, 200))
        assertFalse(FakePreferences.getString("writing_stats", null)!!.contains("100:"))
    }

    @Test
    fun nothingGoesBelowZero() {
        write(100, 1)
        write(101, -1)
        write(101, -1)
        write(101, 3)
        assertEquals(3, words(1, 101))
        assertEquals(3, words(null, 101))
    }

    @Test
    fun aWordTakenBackOnTheNextDayDoesNotHideTheNextOne() {
        write(100, 1)
        write(101, -1)
        write(101, 1)
        assertEquals(1, words(1, 101))
    }

    @Test
    fun clearingStartsOver() {
        write(100, 5)
        WritingStats.clear(context)
        assertEquals(0, words(null, 100))
        assertNull(WritingStats.since(context))
    }
}
