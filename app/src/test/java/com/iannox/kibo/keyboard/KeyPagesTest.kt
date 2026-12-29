package com.iannox.kibo.keyboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.PageEngine
import com.iannox.kibo.prefs.KiboPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeyPagesTest {

    @get:Rule
    val files = TemporaryFolder()

    private object Engine : PageEngine {
        var layout = KrustBridge.LAYOUT_LETTERS
        var shift = KrustBridge.SHIFT_OFF
        override fun getLayoutMode() = layout
        override fun getShiftState() = shift
        override fun getImeAction() = 0
        override fun getAlternates(code: Int) = ";:"
    }

    private lateinit var context: FakeContext
    private lateinit var pages: KeyPages

    @Before
    fun setUp() {
        context = FakeContext(files.root)
        Engine.layout = KrustBridge.LAYOUT_LETTERS
        Engine.shift = KrustBridge.SHIFT_OFF
        pages = KeyPages(context, Engine)
        pages.reloadPreferences()
    }

    private fun write(lang: String) {
        KiboPrefs.prefs(context).edit().putString("active_language_code", lang).apply()
        pages.rows(0f)
    }

    private fun codes() = pages.rows(0f).flatten().map { it.code }

    @Test
    fun eachPageHasItsOwnKeys() {
        assertTrue('q'.code in codes())
        Engine.layout = KrustBridge.LAYOUT_SYMBOLS
        assertEquals('1'.code, codes().first())
        assertTrue(KrustBridge.KEY_TO_LETTERS in codes())
        Engine.layout = KrustBridge.LAYOUT_SYMBOLS_ALT
        assertTrue(CustomLayouts.DEFAULT_SYM2_CHARS[0].code in codes())
        Engine.layout = KrustBridge.LAYOUT_NUMPAD
        assertEquals('7'.code, codes().first())
    }

    @Test
    fun aHeldNumpadCoversThePageItWasOpenedFromAndGoesBackToTheLetters() {
        pages.numpadHeld = true
        assertEquals(KrustBridge.LAYOUT_NUMPAD, pages.layoutMode)
        assertTrue(KeySpec.KEY_EXIT_NUMPAD_OVERRIDE in codes())
        Engine.layout = KrustBridge.LAYOUT_SYMBOLS
        assertTrue(KrustBridge.KEY_TO_LETTERS in codes())
        pages.numpadHeld = false
        assertEquals(KrustBridge.LAYOUT_SYMBOLS, pages.layoutMode)
    }

    @Test
    fun theNumpadOfANumberFieldHasNoWayOut() {
        Engine.layout = KrustBridge.LAYOUT_NUMPAD
        assertFalse(KrustBridge.KEY_TO_LETTERS in codes())
        assertFalse(KeySpec.KEY_EXIT_NUMPAD_OVERRIDE in codes())
    }

    @Test
    fun theNumpadCountsTheWayItIsSet() {
        KeyboardSettings.NUMPAD_LAYOUT.set(context, KeyboardSettings.NUMPAD_PHONE)
        pages.reloadPreferences()
        pages.numpadHeld = true
        assertEquals('1'.code, codes().first())
    }

    @Test
    fun theUsersSignsAreOnTheNumpadThatOpensOverTheLetters() {
        CustomLayouts.assignNumpadSign(context, 0, '€')
        CustomLayouts.assignNumpadSign(context, 1, '.')
        assertEquals("the comma went where the period was", "€.,", CustomLayouts.numpadSigns(context))
        pages.reloadPreferences()
        pages.numpadHeld = true
        assertTrue('€'.code in codes())
        pages.numpadHeld = false
        Engine.layout = KrustBridge.LAYOUT_NUMPAD
        assertFalse("a field for numbers would drop it", '€'.code in codes())
    }

    @Test
    fun aPhoneFieldHasTheSignsOfPhoneNumbers() {
        Engine.layout = KrustBridge.LAYOUT_NUMPAD
        assertFalse('+'.code in codes())
        pages.fieldKind = FieldKind.PHONE
        assertTrue(codes().containsAll("+*#".map { it.code }))
        assertTrue("(" in pages.alternatesOf('+'.code))
        assertTrue("," in pages.alternatesOf('*'.code))
    }

    @Test
    fun numberRowsFollowTheirOwnSettings() {
        assertFalse('1'.code in codes())
        KeyboardSettings.NUMBER_ROW.set(context, true)
        KeyboardSettings.SYMBOLS_NUMBER_ROW.set(context, false)
        pages.reloadPreferences()
        assertEquals('1'.code, codes().first())
        Engine.layout = KrustBridge.LAYOUT_SYMBOLS
        assertFalse('1'.code in codes())
    }

    @Test
    fun aHeldLetterOffersItsAccentsAndTheDigitOfItsPlace() {
        write("IT")
        assertTrue(pages.alternatesOf('e'.code).containsAll(listOf("è", "3")))
        assertFalse(pages.alternatesOf('a'.code).any { it[0].isDigit() })
        write("FR")
        assertTrue("1" in pages.alternatesOf('a'.code))
        assertFalse(pages.alternatesOf('q'.code).any { it[0].isDigit() })
    }

    @Test
    fun aHeldDigitOffersItsPowerAndFractionsWhereverItIs() {
        for (layout in listOf(KrustBridge.LAYOUT_LETTERS, KrustBridge.LAYOUT_SYMBOLS)) {
            Engine.layout = layout
            assertEquals(listOf("²", "⅔", "⅖", "₂"), pages.alternatesOf('2'.code))
        }
        pages.numpadHeld = true
        assertEquals("½", pages.alternatesOf('1'.code)[1])
        KeyboardSettings.DIGIT_SIGNS.set(context, KeyboardSettings.DIGIT_SIGNS_POWERS)
        pages.reloadPreferences()
        assertEquals(listOf("⁶"), pages.alternatesOf('6'.code))
        KeyboardSettings.DIGIT_SIGNS.set(context, KeyboardSettings.DIGIT_SIGNS_NONE)
        pages.reloadPreferences()
        assertEquals(emptyList<String>(), pages.alternatesOf('6'.code))
    }

    @Test
    fun accentsChosenForALetterTakeThePlaceOfItsOwn() {
        write("IT")
        pages.rows(0f)
        CustomLayouts.setHeldSigns(context, 'e', listOf("ē", "€", "👍"))
        CustomLayouts.setHeldSigns(context, 'ñ', listOf("ń"))
        CustomLayouts.setHeldSigns(context, 'o', emptyList())
        pages.reloadPreferences()
        assertEquals(listOf("ē", "€", "👍"), pages.alternatesOf('e'.code))
        assertEquals(listOf("ń"), pages.alternatesOf('ñ'.code))
        assertEquals(emptyList<String>(), pages.alternatesOf('o'.code))
        assertEquals("no digit in the corner once it is not offered", 'ē', pages.cornerChar('e'.code))
        assertNull(pages.cornerChar('o'.code))
        Engine.shift = KrustBridge.SHIFT_ONCE
        assertEquals(listOf("Ē", "€", "👍"), pages.alternatesOf('E'.code))
    }

    @Test
    fun signsChosenForAKeyTakeThePlaceOfItsOwn() {
        CustomLayouts.setHeldSigns(context, '2', listOf("⅔", "€", "👍"))
        CustomLayouts.setHeldSigns(context, '+', emptyList())
        KeyboardSettings.DIGIT_SIGNS.set(context, KeyboardSettings.DIGIT_SIGNS_NONE)
        pages.reloadPreferences()
        assertEquals(listOf("⅔", "€", "👍"), pages.alternatesOf('2'.code))
        assertEquals(emptyList<String>(), pages.alternatesOf('+'.code))
        assertEquals(listOf(";", ":"), pages.alternatesOf('-'.code))
        Engine.layout = KrustBridge.LAYOUT_NUMPAD
        assertEquals("a field for numbers", emptyList<String>(), pages.alternatesOf('2'.code))

        CustomLayouts.reset(context)
        CustomLayouts.setHeldSigns(context, '+', null)
        assertEquals("keys back in place keep their signs", setOf('2'.code), CustomLayouts.heldSigns(context).keys)
    }

    @Test
    fun aFieldForNumbersOffersNoSignsOnItsDigits() {
        Engine.layout = KrustBridge.LAYOUT_NUMPAD
        assertEquals(emptyList<String>(), pages.alternatesOf('2'.code))
    }

    @Test
    fun accentsAreCapitalOnlyWhereTheLettersAre() {
        write("IT")
        Engine.shift = KrustBridge.SHIFT_ONCE
        assertTrue("È" in pages.alternatesOf('e'.code))
        Engine.layout = KrustBridge.LAYOUT_SYMBOLS
        assertTrue("è" in pages.alternatesOf('e'.code))
    }

    @Test
    fun aHeldPeriodOffersDomainsInAnAddress() {
        write("IT")
        assertEquals(listOf(";", ":"), pages.alternatesOf('.'.code))
        pages.fieldKind = FieldKind.EMAIL
        assertEquals(".com", pages.alternatesOf('.'.code).first())
        assertTrue('@'.code in codes())
    }

    @Test
    fun emojiOpenFromTheCommaOnlyWithoutAKeyOfTheirOwn() {
        assertEquals(listOf(KeyTouches.EMOJI_OPENER, ";", ":"), pages.alternatesOf(','.code))
        assertFalse(KeySpec.KEY_EMOJI in codes())
        KeyboardSettings.EMOJI_KEY_PLACEMENT.set(context, KeyboardSettings.EMOJI_KEY_OWN)
        pages.reloadPreferences()
        assertEquals(listOf(";", ":"), pages.alternatesOf(','.code))
        assertTrue(KeySpec.KEY_EMOJI in codes())
    }

    @Test
    fun aSwipeUpTypesTheUsersChoiceInTheCaseOfTheLetters() {
        write("IT")
        assertEquals('3', pages.cornerChar('e'.code))
        KeyboardSettings.setSwipeUpChoice(context, 'e', 'è')
        pages.reloadPreferences()
        assertEquals('è', pages.cornerChar('e'.code))
        Engine.shift = KrustBridge.SHIFT_CAPS
        assertEquals('È', pages.cornerChar('e'.code))
    }
}
