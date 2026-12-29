package com.iannox.kibo.keyboard

import android.view.inputmethod.EditorInfo
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.words.Languages
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyRowsTest {

    private val whole = KeyRows(EditorInfo.IME_ACTION_NONE, splitGap = 0f)
    private val split = KeyRows(EditorInfo.IME_ACTION_NONE, splitGap = 2f)

    private fun KeyRows.letters(
        lang: String,
        shiftState: Int = KrustBridge.SHIFT_OFF,
        numberRow: Boolean = false,
        emojiKey: Boolean = false
    ) = letters(KeyboardLayouts.defaultLetterRows(lang), shiftState, numberRow, ',', emojiKey)

    /** One line per row: the keys, "_" for the space bar, with the weights that are not 1. */
    private fun show(rows: List<List<KeySpec>>) = rows.map { row ->
        row.joinToString(" ") { key ->
            val name = when {
                key.isSpacer -> "gap"
                key.code == ' '.code -> "_"
                key.code == KrustBridge.KEY_ENTER -> "enter"
                key.code == KeySpec.KEY_EMOJI -> "emoji"
                else -> key.label
            }
            if (key.weight == 1f) name else name + "*" + key.weight
        }
    }

    @Test
    fun qwertyCentresItsShorterRow() {
        assertEquals(
            listOf(
                "q w e r t y u i o p",
                "gap*0.5 a s d f g h j k l gap*0.5",
                "⇧*1.5 z x c v b n m ⌫*1.5",
                "?123*1.5 , _*5.0 . enter*1.5"
            ),
            show(whole.letters("IT"))
        )
    }

    @Test
    fun theSplitKeyboardParts() {
        assertEquals(
            listOf(
                "1 2 3 4 5 gap*2.0 6 7 8 9 0",
                "q w e r t gap*2.0 y u i o p",
                "gap*0.5 a s d f g gap*2.0 h j k l gap*0.5",
                "⇧*1.5 z x c v gap*2.0 b n m ⌫*1.5",
                "?123*1.5 emoji , _*1.5 gap*2.0 _*2.5 . enter*1.5"
            ),
            show(split.letters("EN", numberRow = true, emojiKey = true))
        )
    }

    @Test
    fun everyRowOfAPageIsAsWideAsTheOthers() {
        for (rows in listOf(whole, split)) {
            for (lang in Languages.SUPPORTED) for (emoji in listOf(false, true)) {
                val page = rows.letters(lang, emojiKey = emoji)
                // The bottom row holds the same keys in every language, whatever the letters take.
                assertEquals(lang, 1, page.dropLast(1).map(::width).toSet().size)
                assertEquals(lang, width(rows.letters(lang).last()), width(page.last()), 0.0)
            }
            assertEquals(1, rows.symbols(CustomLayouts.DEFAULT_SYM1_CHARS, true).map(::width).toSet().size)
            assertEquals(1, rows.moreSymbols(CustomLayouts.DEFAULT_SYM2_CHARS, true).map(::width).toSet().size)
        }
        assertEquals(1, whole.numpad(null).map(::width).toSet().size)
        assertEquals(1, whole.numpad(KrustBridge.KEY_TO_LETTERS, space = true).map(::width).toSet().size)
    }

    private fun width(row: List<KeySpec>) = row.sumOf { it.weight.toDouble() }

    @Test
    fun shiftChangesTheLabelsButNotTheCodes() {
        val lower = whole.letters("DE").flatten()
        val upper = whole.letters("DE", KrustBridge.SHIFT_ONCE).flatten()
        assertEquals(lower.map { it.code }, upper.map { it.code })
        assertEquals("Q W E R T Z U I O P Ü", show(whole.letters("DE", KrustBridge.SHIFT_ONCE)).first())
        assertEquals("⇪", whole.letters("DE", KrustBridge.SHIFT_CAPS).flatten().first { it.code == KrustBridge.KEY_SHIFT }.label)
    }

    @Test
    fun symbolPagesHoldEveryCharacterOnce() {
        assertEquals(
            listOf(
                "@ # € _ & - + ( ) /",
                "=\\<*1.5 * \" ' : ; ! ? ⌫*1.5",
                "ABC*1.5 , _*5.0 . enter*1.5"
            ),
            show(whole.symbols(CustomLayouts.DEFAULT_SYM1_CHARS, numberRow = false))
        )
        val typed = whole.moreSymbols(CustomLayouts.DEFAULT_SYM2_CHARS, numberRow = false).flatten()
            .filter { it.code > ' '.code }
        assertEquals(CustomLayouts.DEFAULT_SYM2_CHARS, typed.joinToString("") { it.label })
        assertEquals(CustomLayouts.DEFAULT_SYM2_CHARS.map { it.code }, typed.map { it.code })
    }

    @Test
    fun theNumpadOffersAWayBackOnlyWhereThereIsOne() {
        val held = listOf("7 8 9 -", "4 5 6 ,", "1 2 3 ⌫", "ABC 0 . enter")
        assertEquals(held, show(whole.numpad(KrustBridge.KEY_TO_LETTERS)))
        assertEquals(held.dropLast(1) + "_ 0 . enter", show(whole.numpad(null)))
        assertEquals(
            listOf("7 8 9 +", "4 5 6 *", held[2], "_ 0 # enter"),
            show(whole.numpad(null, signs = CustomLayouts.PHONE_SIGNS))
        )
        assertEquals(
            listOf("1 2 3 -", "4 5 6 ,", "7 8 9 ⌫", "ABC 0 . enter"),
            show(whole.numpad(KrustBridge.KEY_TO_LETTERS, layout = KeyboardSettings.NUMPAD_PHONE))
        )
        val withSpace = listOf("7 8 9 -", "4 5 6 _", "1 2 3 ⌫", "ABC 0 ,*0.5 .*0.5 enter")
        assertEquals(withSpace, show(whole.numpad(KrustBridge.KEY_TO_LETTERS, space = true)))
        assertEquals(
            listOf("7 8 9 €", "4 5 6 _", "1 2 3 ⌫", "ABC 0 /*0.5 .*0.5 enter"),
            show(whole.numpad(KrustBridge.KEY_TO_LETTERS, signs = "€/.", space = true))
        )
        assertEquals("it has one already", show(whole.numpad(null)), show(whole.numpad(null, space = true)))
        // It is never split: its keys are already few and wide.
        assertEquals(held, show(split.numpad(KrustBridge.KEY_TO_LETTERS)))
    }

    @Test
    fun enterShowsWhatTheFieldAsksOfIt() {
        fun icon(action: Int) = KeyRows(action, 0f).letters("IT").last().last().iconRes
        assertEquals(R.drawable.ic_key_enter_search, icon(EditorInfo.IME_ACTION_SEARCH))
        assertEquals(R.drawable.ic_key_enter_send, icon(EditorInfo.IME_ACTION_SEND))
        assertEquals(R.drawable.ic_key_enter_go, icon(EditorInfo.IME_ACTION_NEXT))
        assertEquals(R.drawable.ic_key_enter_done, icon(EditorInfo.IME_ACTION_DONE))
        assertEquals(R.drawable.ic_key_enter_return, icon(EditorInfo.IME_ACTION_UNSPECIFIED))
    }
}
