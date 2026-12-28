package com.iannox.kibo.answers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SumsTest {
    private fun comma(text: String) = Sums.endOf(text, commaDecimals = true)
    private fun point(text: String) = Sums.endOf(text, commaDecimals = false)

    private fun comes(expected: String, text: String) = assertEquals(text, expected, comma(text)?.result)
    private fun none(vararg texts: String) = texts.forEach { assertNull(it, comma(it)?.result) }

    @Test
    fun followsTheOrderOfTheSigns() {
        comes("37,50", "12,50*3")
        comes("14", "2+3*4")
        comes("20", "(2+3)*4")
        comes("-1", "2-3+0")
        comes("6", "12/2")
        comes("12", "3x4")
        comes("12", "3 × 4")
        comes("4", "8÷2")
        comes("-6", "2*-3")
    }

    @Test
    fun percentagesAreTakenFromWhatComesBefore() {
        comes("220", "200+10%")
        comes("63,75", "75-15%")
        comes("20", "200*10%")
        comes("33", "10+20+10%")
    }

    @Test
    fun writesNumbersTheWayTheSumDoes() {
        comes("4,71", "3,14*1,5")
        comes("3", "1,5*2")
        comes("25", "12,50*2")
        comes("2,50", "1,25+1,25")
        comes("0,3", "0,1+0,2")
        comes("7.5", "2.5*3")
        assertEquals("7,5", point("2,5*3")?.result)
        assertEquals("0.5", point("1/2=")?.result)
        comes("0,5", "1/2=")
    }

    @Test
    fun aSeparatorBeforeThreeDigitsReadsAsInTheLanguage() {
        comes("3.000", "1.500*2")
        assertEquals("3", point("1.500*2")?.result)
        assertEquals("3,000", point("1,500*2")?.result)
        comes("2.501", "1.250,50*2")
        comes("2.001.000", "1.000.500*2")
        comes("0,25", "0,125*2")
        none("1.50,2*2", "1,2,3+1", "1.5+1,5")
    }

    @Test
    fun whatNeverEndsIsRoundedAndSaysSo() {
        val third = comma("100/3")!!
        assertEquals("33,33", third.result)
        assertEquals("≈33,33", third.equation)
        comes("0,143", "1/7+0")
        comes("0,333", "1/3=")
        assertEquals("=4", comma("12/3")?.equation)
    }

    @Test
    fun replacesOnlyTheSumAndMayKeepIt() {
        val sum = comma("le pizze 8,50 * 4")!!
        assertEquals("8,50 * 4", sum.written)
        assertEquals("34", sum.result)
        assertEquals(" = 34", sum.equation)
        assertEquals("3+4", comma("in tutto (3+4")?.written)
        assertEquals("3+4", comma("- 3+4")?.written)
    }

    @Test
    fun afterTheEqualsSignOnlyTheResultIsMissing() {
        for ((text, result) in listOf("12*3=" to "36", "12 * 3 =" to " 36", "12 * 3 = " to "36", "10-4=" to "6", "25/12=" to "2,08")) {
            val sum = comma(text)!!
            assertEquals(text, "", sum.written)
            assertEquals(text, result, sum.result)
            assertNull(sum.equation)
        }
    }

    @Test
    fun datesRangesAndPhoneNumbersAreNoSums() {
        none("25/12", "10/3", "25/12/2026", "2026-12-26", "10-20", "333-1234567", "05+3", "24/7")
        comes("5", "20/4")
        comes("40", "120/3")
        comes("-10", "10 - 20")
    }

    @Test
    fun ordinaryTextIsNoSum() {
        none(
            "", "=", "12", "-12", "12%", "ciao", "ciao 3", "a3+4", "http://a.it/3/4", "1.2.3", "3+", "3+4 ", "(3)", "3/0",
            "c'è 2 3", "+39 333 1234567", "12:30-1", "1234567890123456+1"
        )
    }
}
