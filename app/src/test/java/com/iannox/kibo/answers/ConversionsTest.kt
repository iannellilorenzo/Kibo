package com.iannox.kibo.answers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversionsTest {
    private fun of(text: String, comma: Boolean = true, toImperial: Boolean = false) = Conversions.endOf(text, comma, toImperial)

    private fun comes(expected: String, text: String) = assertEquals(text, expected, of(text)?.result)

    @Test
    fun foreignMeasuresBecomeMetric() {
        comes("8,05 km", "5 miglia")
        comes("1,83 m", "6 ft")
        comes("81,3 cm", "32 pollici")
        comes("68 kg", "150 lbs")
        comes("227 g", "8 oz")
        comes("37,9 l", "10 galloni")
        comes("96,6 km/h", "60 mph")
        comes("473 ml", "2 cups")
        comes("92,9 m²", "1000 sq ft")
        comes("113 km/h", "70 miglia all’ora")
    }

    @Test
    fun degreesCanBeBelowZeroAndMeasuresCanNot() {
        comes("21,1 °C", "70 °F")
        comes("21,1 °C", "fuori ci sono 70°F")
        comes("-40 °C", "-40 °F")
        comes("0 °C", "32 F")
        comes("37,8 °C", "100 gradi Fahrenheit")
        assertNull(of("70 f"))
        assertNull(of("-5 miglia"))
    }

    @Test
    fun metricOnesChangeOnlyIfAsked() {
        assertNull(of("10 km"))
        assertEquals("6,21 mi", of("10 km", toImperial = true)?.result)
        assertEquals("68 °F", of("20 °C", toImperial = true)?.result)
        assertEquals("5,91 ft", of("1,80 m", toImperial = true)?.result)
        assertEquals("8,05 km", of("5 miglia", toImperial = true)?.result)
    }

    @Test
    fun numbersAreReadAndWrittenAsTheTextDoes() {
        comes("8,85 km", "5,5 miglia")
        comes("8.85 km", "5.5 miglia")
        assertEquals("8.05 km", of("5 miles", comma = false)?.result)
        comes("4.023 km", "2.500 miglia")
        assertEquals("4.02 km", of("2.500 miles", comma = false)?.result)
        comes("0,142 g", "0,005 oz")
        comes("0 km", "0 miglia")
        comes("0,805 km", "0,5 miglia")
    }

    @Test
    fun itTakesThePlaceOfTheMeasureOrFollowsIt() {
        val measure = of("sono 5 miglia")!!
        assertEquals("5 miglia", measure.written)
        assertEquals(" (8,05 km)", measure.equation)
        assertEquals("5mi", of("altre 5mi")?.written)
        assertEquals("5 miglia", of("alle 8 ho corso 5 miglia")?.written)
        assertEquals("5 miglia", of("5 miglia\n5 miglia")?.written)
    }

    @Test
    fun aPartOfAMeasureIsNotOne() {
        for (text in listOf("5 feet 10 inches", "5-10 miglia", "5 - 10 miglia", "da 5 a 10 miglia", "3 or 5 miles", "3 x 5 ft", "1 500 miles")) {
            assertNull(text, of(text)?.result)
        }
    }

    @Test
    fun aUnitThatIsAlsoAWordNeedsMoreThanANumber() {
        assertNull(of("alle 8 mi"))
        assertEquals("8.05 km", of("5 mi", comma = false)?.result)
        assertNull(of("ho il 5G", toImperial = true))
        assertEquals("0,176 oz", of("5 g", toImperial = true)?.result)
    }

    @Test
    fun ordinaryTextHoldsNoMeasure() {
        for (text in listOf("", "miglia", "5", "5 ", "5 in", "5 miglia ", "5 miglia\n", "a5 mi", "1/2 miglia", "5 migliaia", "€5 pounds", "12:30 mi", "3 feet of", "2 mi\nft")) {
            assertNull(text, of(text, toImperial = true)?.result)
        }
    }
}
