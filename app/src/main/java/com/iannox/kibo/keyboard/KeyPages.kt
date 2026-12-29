package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.PageEngine
import com.iannox.kibo.clipboard.Addresses
import com.iannox.kibo.keyboard.KeySpec.Companion.KEY_EXIT_NUMPAD_OVERRIDE
import com.iannox.kibo.words.LanguageSettings

/** Which keys the page on show has, for the user's layout and the field written in, and what holding them offers. */
internal class KeyPages(private val context: Context, private val engine: PageEngine) {
    /**
     * Addresses get their own keys: "/" or "@" by the space bar, domains on the period. Phone numbers
     * get their signs on the numpad.
     */
    var fieldKind = FieldKind.TEXT

    /** The numpad a long press opened, over the page the engine is on. */
    var numpadHeld = false

    val layoutMode: Int get() = if (numpadHeld) KrustBridge.LAYOUT_NUMPAD else engine.getLayoutMode()

    private var numberRow = false
    private var symbolsNumberRow = true
    private var numpadLayout = KeyboardSettings.NUMPAD_COMPUTER
    private var numpadSpace = false
    private var numpadSigns = CustomLayouts.DEFAULT_NUMPAD_SIGNS
    private var digitSigns = KeyboardSettings.DIGIT_SIGNS_LOW_TOO
    private var heldSigns: Map<Int, List<String>> = emptyMap()
    private var emojiKeyPlacement = KeyboardSettings.EMOJI_KEY_COMMA
    private var sym1Chars = CustomLayouts.DEFAULT_SYM1_CHARS
    private var sym2Chars = CustomLayouts.DEFAULT_SYM2_CHARS
    private var swipeUpChoices: Map<Char, Char> = emptyMap()

    // The letter layout's top row: a key's digit alternate follows its place there (AZERTY's a gets 1).
    private var letterTopRow = ""

    fun reloadPreferences() {
        numberRow = KeyboardSettings.NUMBER_ROW.get(context)
        symbolsNumberRow = KeyboardSettings.SYMBOLS_NUMBER_ROW.get(context)
        numpadLayout = KeyboardSettings.NUMPAD_LAYOUT.get(context)
        numpadSpace = KeyboardSettings.NUMPAD_SPACE.get(context) != KeyboardSettings.NUMPAD_SPACE_NONE
        numpadSigns = CustomLayouts.numpadSigns(context)
        digitSigns = KeyboardSettings.DIGIT_SIGNS.get(context)
        heldSigns = CustomLayouts.heldSigns(context)
        emojiKeyPlacement = KeyboardSettings.EMOJI_KEY_PLACEMENT.get(context)
        sym1Chars = CustomLayouts.sym1Chars(context)
        sym2Chars = CustomLayouts.sym2Chars(context)
        swipeUpChoices = KeyboardSettings.getSwipeUpChoices(context)
    }

    /** [splitGap] is the weight of the space between the halves of a split keyboard, 0 for a whole one. */
    fun rows(splitGap: Float): List<List<KeySpec>> {
        val rows = KeyRows(engine.getImeAction(), splitGap)
        return when (layoutMode) {
            KrustBridge.LAYOUT_SYMBOLS -> rows.symbols(sym1Chars, symbolsNumberRow)
            KrustBridge.LAYOUT_SYMBOLS_ALT -> rows.moreSymbols(sym2Chars, symbolsNumberRow)
            KrustBridge.LAYOUT_NUMPAD -> rows.numpad(
                when {
                    !numpadHeld -> null
                    engine.getLayoutMode() == KrustBridge.LAYOUT_SYMBOLS -> KrustBridge.KEY_TO_LETTERS
                    else -> KEY_EXIT_NUMPAD_OVERRIDE
                },
                signs = when {
                    fieldKind == FieldKind.PHONE -> CustomLayouts.PHONE_SIGNS
                    numpadHeld -> numpadSigns
                    // Such a field takes no others.
                    else -> CustomLayouts.DEFAULT_NUMPAD_SIGNS
                },
                layout = numpadLayout,
                space = numpadSpace
            )
            else -> {
                val letters = CustomLayouts.letterRows(context, LanguageSettings.getActiveLanguage(context))
                letterTopRow = letters[0]
                rows.letters(
                    letters,
                    engine.getShiftState(),
                    numberRow,
                    KeyboardLayouts.commaKey(fieldKind),
                    emojiKey = emojiKeyPlacement == KeyboardSettings.EMOJI_KEY_OWN
                )
            }
        }
    }

    /** What a long press on [code] offers: accents, domain endings in addresses, or symbols. */
    fun alternatesOf(code: Int): List<String> {
        val lang = LanguageSettings.getActiveLanguage(context)
        val upper = engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS && isShifted()
        KeyboardLayouts.letterAlternates(code, lang, upper, letterTopRow)?.let { return it.map(Char::toString) }
        if (code == '.'.code) KeyboardLayouts.periodAlternates(fieldKind, lang)?.let { return it }
        KeyboardLayouts.digitAlternates(code, low = digitSigns == KeyboardSettings.DIGIT_SIGNS_LOW_TOO)?.let { signs ->
            // A field for numbers alone takes none of them.
            if (engine.getLayoutMode() == KrustBridge.LAYOUT_NUMPAD) return emptyList()
            return heldSigns[code] ?: if (digitSigns == KeyboardSettings.DIGIT_SIGNS_NONE) emptyList() else signs
        }
        if (fieldKind == FieldKind.PHONE) KeyboardLayouts.phoneAlternates(code)?.let { return it }
        val symbols = heldSigns[code] ?: engine.getAlternates(code).map(Char::toString)
        val opensEmoji = code == ','.code && emojiKeyPlacement == KeyboardSettings.EMOJI_KEY_COMMA
        return if (opensEmoji) listOf(KeyTouches.EMOJI_OPENER) + symbols else symbols
    }

    /** What a swipe up on [code] types now. */
    fun cornerChar(code: Int): Char? = cornerChar(code, LanguageSettings.getActiveLanguage(context), isShifted())

    fun cornerChar(code: Int, lang: String, upper: Boolean): Char? =
        KeyboardLayouts.letterHint(code, lang, upper, letterTopRow, swipeUpChoices[code.toChar().lowercaseChar()])

    private fun isShifted() = engine.getShiftState() > KrustBridge.SHIFT_OFF
}
