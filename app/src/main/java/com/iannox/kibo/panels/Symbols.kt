package com.iannox.kibo.panels

import android.content.Context
import android.graphics.Paint
import com.iannox.kibo.R
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP

/** The signs no key has, by what they are for, and those the user keeps at hand. */
internal object Symbols {
    /** [wide]: each takes the room of two or three signs. */
    class Section(val name: Int, val icon: String, val signs: List<String>, val wide: Boolean = false) {
        /** Android draws an empty box for a sign none of its fonts has. */
        fun shown(): List<String> =
            // Only asked of single signs: a face is never one glyph.
            if (wide) signs else signs.filter(Paint()::hasGlyph)
    }

    const val KEY_FAVORITES = "favorite_symbols"
    private const val MAX_FAVORITES = 48

    private fun signs(text: String) = text.split(' ')

    val SECTIONS = listOf(
        Section(R.string.symbols_arrows, "→", signs("→ ← ↑ ↓ ↔ ↕ ↗ ↘ ↙ ↖ ⇒ ⇐ ⇑ ⇓ ⇔ ➜ ➔ ➤ ► ◄ ▲ ▼ ↩ ↪ ↻ ↺ ⟶ ⟵ ↳ ↲ ⤴ ⤵")),
        Section(R.string.symbols_marks, "✓", signs("✓ ✔ ✗ ✘ ★ ☆ • ◦ ‣ ▪ ▫ ■ □ ● ○ ◆ ◇ ♥ ♡ ♦ ♣ ♠ ♪ ♫ ☐ ☑ ☒ ✦ ✧ ❖ ※ ⁂ † ‡ § ¶ № ℡ ™ ® © ℗ ª º")),
        Section(R.string.symbols_quotes, "«", signs("« » ‹ › “ ” „ ‟ ‘ ’ ‚ – — ― … · ¡ ¿ ‽ ⁇ ⁉ ‖ ¦ ‰ 「 」 【 】 〈 〉 ⟨ ⟩")),
        Section(
            R.string.symbols_numbers, "½",
            signs("½ ⅓ ⅔ ¼ ¾ ⅕ ⅖ ⅗ ⅘ ⅙ ⅛ ⅜ ⅝ ⅞ ⁰ ¹ ² ³ ⁴ ⁵ ⁶ ⁷ ⁸ ⁹ ⁺ ⁻ ⁿ ₀ ₁ ₂ ₃ ₄ ₅ ₆ ₇ ₈ ₉ ① ② ③ ④ ⑤ ⑥ ⑦ ⑧ ⑨ ⑩ Ⅰ Ⅱ Ⅲ Ⅳ Ⅴ Ⅵ Ⅶ Ⅷ Ⅸ Ⅹ")
        ),
        Section(R.string.symbols_math, "∑", signs("± × ÷ ≈ ≠ ≤ ≥ ≡ ∞ √ ∛ ∑ ∏ ∫ ∂ ∆ ∇ ∈ ∉ ⊂ ⊃ ∩ ∪ ∧ ∨ ¬ ∀ ∃ ∅ ∝ ∠ ⊥ ∥ ° ′ ″ ℃ ℉ µ π Ω α β γ δ ε θ λ μ σ φ ω")),
        Section(R.string.symbols_currencies, "€", signs("€ $ £ ¥ ¢ ₿ ₹ ₽ ₩ ₺ ₴ ₪ ₫ ฿ ₦ ₱ ₲ ₡ ₵ ₸ ₼ ₾ ƒ ₣")),
        Section(
            R.string.symbols_kaomoji, "ツ",
            listOf(
                "ツ", "¯\\_(ツ)_/¯", "(•‿•)", "(◕‿◕)", "(^_^)", "(^▽^)", "ʕ•ᴥ•ʔ", "(≧◡≦)", "(｡♥‿♥｡)", "(づ｡◕‿‿◕｡)づ", "(っ◔◡◔)っ",
                "♡(˘▽˘)", "(*^‿^*)", "\\(^o^)/", "ヽ(•‿•)ノ", "(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧", "(•̀ᴗ•́)و", "ᕦ(ò_óˇ)ᕤ", "( ͡° ͜ʖ ͡°)", "(¬‿¬)", "(⌐■_■)",
                "(¬_¬)", "(-_-)", "(－‸ლ)", "ಠ_ಠ", "(ಠ_ಠ)", "(・_・;)", "(°ロ°)", "(⊙_⊙)", "(O_O)", "(>_<)", "(；一_一)",
                "(╥﹏╥)", "(T_T)", "(ಥ﹏ಥ)", "(｡•́︿•̀｡)", "(╯°□°)╯︵ ┻━┻", "┬─┬ノ( º _ ºノ)", "(ง'̀-'́)ง", "(҂◡_◡)", "zzz (－_－)", "(=^･ω･^=)"
            ),
            wide = true
        )
    )

    fun favorites(context: Context): List<String> =
        KiboPrefs.prefs(context).getString(KEY_FAVORITES, null).orEmpty().split(SEP).filter { it.isNotEmpty() }

    /** Whether [sign] is one of them now. */
    fun toggleFavorite(context: Context, sign: String): Boolean {
        val before = favorites(context)
        val adds = sign !in before
        val after = if (adds) (before + sign).takeLast(MAX_FAVORITES) else before - sign
        KiboPrefs.prefs(context).edit().putString(KEY_FAVORITES, after.joinToString(SEP)).apply()
        return adds
    }
}
