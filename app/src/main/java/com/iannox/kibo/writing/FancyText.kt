package com.iannox.kibo.writing

import com.iannox.kibo.R
import java.text.Normalizer

/** Letters that look bold, handwritten or circled wherever they are pasted, as they are signs of their own. */
internal object FancyText {
    /** Where each style has its "A", "a" and "0"; null where it has none and the plain ones stay. */
    enum class Style(private val capitals: Int, private val small: Int, private val zero: Int?, val label: Int) {
        BOLD(0x1D5D4, 0x1D5EE, 0x1D7EC, R.string.fancy_bold),
        ITALIC(0x1D608, 0x1D622, null, R.string.fancy_italic),
        SCRIPT(0x1D4D0, 0x1D4EA, null, R.string.fancy_script),
        GOTHIC(0x1D56C, 0x1D586, null, R.string.fancy_gothic),
        OUTLINED(0x1D538, 0x1D552, 0x1D7D8, R.string.fancy_outlined),
        TYPEWRITER(0x1D670, 0x1D68A, 0x1D7F6, R.string.fancy_typewriter),
        CIRCLED(0x24B6, 0x24D0, 0x245F, R.string.fancy_circled),
        SQUARED(0x1F130, 0x1F130, null, R.string.fancy_squared),
        WIDE(0xFF21, 0xFF41, 0xFF10, R.string.fancy_wide),
        SMALL_CAPS('A'.code, 0, null, R.string.fancy_small_caps);

        internal fun signOf(plain: Char): String = when {
            this == OUTLINED && plain in EARLIER_OUTLINED -> EARLIER_OUTLINED.getValue(plain)
            this == SMALL_CAPS && plain in 'a'..'z' -> SMALL_CAPITALS[plain - 'a'].toString()
            // Added to Unicode after the other digits, away from them.
            this == CIRCLED && plain == '0' -> "⓪"
            plain in 'A'..'Z' -> sign(capitals + (plain - 'A'))
            plain in 'a'..'z' -> sign(small + (plain - 'a'))
            plain in '0'..'9' && zero != null -> sign(zero + (plain - '0'))
            else -> plain.toString()
        }
    }

    private fun sign(codePoint: Int) = String(Character.toChars(codePoint))

    // These were signs before the rest of their alphabet, whose places for them are empty.
    private val EARLIER_OUTLINED = mapOf('C' to "ℂ", 'H' to "ℍ", 'N' to "ℕ", 'P' to "ℙ", 'Q' to "ℚ", 'R' to "ℝ", 'Z' to "ℤ")
    private const val SMALL_CAPITALS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀsᴛᴜᴠᴡxʏᴢ"

    private val PLAIN: Map<String, Char> by lazy {
        buildMap {
            for (style in Style.entries) for (plain in ('A'..'Z') + ('a'..'z') + ('0'..'9')) {
                val sign = style.signOf(plain)
                // The squared letters are only capitals, and read back as such.
                if (sign != plain.toString()) putIfAbsent(sign, plain)
            }
        }
    }

    /** [text] in [style], or plain again if it is in it. Accents stay over their letters. */
    fun toggle(text: String, style: Style): String {
        val plain = plain(text)
        val spelledOut = Normalizer.normalize(plain, Normalizer.Form.NFD).map(style::signOf).joinToString("")
        // Letters without a sign get their accents back, and Korean its syllables.
        val styled = Normalizer.normalize(spelledOut, Normalizer.Form.NFC)
        return if (styled == text) plain else styled
    }

    private fun plain(text: String): String {
        val letters = StringBuilder()
        var at = 0
        while (at < text.length) {
            val sign = String(Character.toChars(text.codePointAt(at)))
            letters.append(PLAIN[sign] ?: sign)
            at += sign.length
        }
        return Normalizer.normalize(letters, Normalizer.Form.NFC)
    }
}
