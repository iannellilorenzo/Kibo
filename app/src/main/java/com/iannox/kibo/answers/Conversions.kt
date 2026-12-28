package com.iannox.kibo.answers

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Puts the measure a text ends with in the other system: "5 miglia" is "8,05 km". */
internal object Conversions {
    private class Measure(val unit: String, val isMetric: Boolean, val change: (BigDecimal) -> BigDecimal)

    private val BY_NAME = HashMap<String, Measure>()

    private fun add(measure: Measure, names: String) = names.split(',').forEach { BY_NAME[it] = measure }

    /** One of the first unit is [factor] of the metric one. */
    private fun pair(names: String, unit: String, factor: String, metric: String, metricNames: String = "") {
        val ratio = factor.toBigDecimal()
        add(Measure(metric, isMetric = false) { it * ratio }, names)
        if (metricNames.isNotEmpty()) add(Measure(unit, isMetric = true) { it.divide(ratio, MathContext.DECIMAL64) }, metricNames)
    }

    init {
        // "in" is left out: in both languages it is first of all a word.
        pair("mi,mile,miles,miglio,miglia", "mi", "1.609344", "km", "km,kilometer,kilometers,kilometre,kilometres,chilometro,chilometri")
        pair("ft,foot,feet,piede,piedi", "ft", "0.3048", "m", "m,meter,meters,metre,metres,metro,metri")
        pair("yd,yard,yards,iarda,iarde", "yd", "0.9144", "m")
        pair("inch,inches,pollice,pollici", "inches", "2.54", "cm", "cm,centimeter,centimeters,centimetre,centimetres,centimetro,centimetri")
        pair("lb,lbs,pound,pounds,libbra,libbre", "lb", "0.45359237", "kg", "kg,kilo,kilos,kilogram,kilograms,chilo,chili,chilogrammo,chilogrammi")
        pair("oz,ounce,ounces,oncia,once", "oz", "28.349523125", "g", "g,gram,grams,grammo,grammi")
        pair("gal,gallon,gallons,gallone,galloni", "gal", "3.785411784", "l", "l,liter,liters,litre,litres,litro,litri")
        pair("cup,cups", "cups", "236.5882365", "ml", "ml")
        pair("mph,miles per hour,miglia all'ora,miglia orarie", "mph", "1.609344", "km/h", "km/h,kmh,chilometri all'ora,chilometri orari")
        pair("sq ft,sqft,square feet,piedi quadrati,piedi quadri", "sq ft", "0.09290304", "m²", "m²,m2,mq,square meters,square metres,metri quadrati,metri quadri")
        pair("acre,acres,acro,acri", "acres", "4046.8564224", "m²")
        val ratio = "1.8".toBigDecimal()
        val freezing = 32.toBigDecimal()
        add(Measure("°C", isMetric = false) { (it - freezing).divide(ratio, MathContext.DECIMAL64) },
            "°f,° f,f,fahrenheit,degrees fahrenheit,gradi fahrenheit")
        add(Measure("°F", isMetric = true) { it * ratio + freezing }, "°c,° c,celsius,degrees celsius,gradi celsius,centigradi,gradi centigradi")
    }

    // The last number of "5-10 miglia", "da 5 a 10 miglia", "3 x 5 ft" or "1 500 miles" is not the whole measure.
    private val MEASURE = Regex(
        "(?<![\\p{L}\\d.,/:+*×÷=€$£-])(?<!\\d ?[\\-–−+*x×/÷]? ?)(?<!\\d (?:a|o|to|or) )([-−]?\\d[\\d.,]*) ?([^\\d\\s][^\\d\\n]{0,24}2?)\\z"
    )

    // In this case they are a letter being typed, "5G" and millions.
    private val NOT_UNITS = setOf("f", "G", "M")

    /**
     * What can take the place of the measure at the end of [text], or follow it. [toImperial]: from metric ones too.
     * [commaDecimals]: as in [Sums.endOf], for any language but English.
     */
    fun endOf(text: String, commaDecimals: Boolean, toImperial: Boolean): Sums.Sum? {
        val match = MEASURE.find(text) ?: return null
        val (number, name) = match.destructured
        val key = name.lowercase().replace('’', '\'')
        val measure = BY_NAME[key]?.takeIf { toImperial || !it.isMetric } ?: return null
        if (name in NOT_UNITS) return null
        // "alle 8 mi sveglio", and "5 minuti" on its way.
        if (key == "mi" && commaDecimals && ' ' in match.value) return null
        if (!number[0].isDigit() && !measure.unit.startsWith("°")) return null
        // "5 feet 10 inches" is one measure: its end alone would leave it half converted.
        if (endOf(text.dropLast(match.value.length).trimEnd(' '), commaDecimals, toImperial) != null) return null
        val result = Sums.changed(number, commaDecimals) { readable(measure.change(it)) } ?: return null
        return Sums.Sum(match.value, "$result ${measure.unit}", " ($result ${measure.unit})")
    }

    /** Three digits, or all those of the whole part. */
    private fun readable(value: BigDecimal): BigDecimal {
        val wholeDigits = value.precision() - value.scale()
        return value.setScale((3 - wholeDigits).coerceAtLeast(0), RoundingMode.HALF_UP)
    }
}
