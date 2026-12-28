package com.iannox.kibo.words

import com.iannox.kibo.KrustBridge

/** The languages Kibo types in, by their two-letter codes. */
object Languages {
    val SUPPORTED = listOf("IT", "EN", "ES", "DE", "FR")
    val ALL: Set<String> = SUPPORTED.toSet()

    /** The supported language a locale or language code names ("it_IT", "es"), if any. */
    fun supported(raw: String?): String? = raw?.trim()?.uppercase()?.take(2)?.takeIf { it in SUPPORTED }

    fun normalize(raw: String?): String = supported(raw) ?: "IT"

    /** [SUPPORTED] is in the engine's bit order: IT = 1, EN = 2, ES = 4, ... */
    fun mask(langCode: String): Int = 1 shl SUPPORTED.indexOf(normalize(langCode))

    fun mask(langs: Set<String>): Int {
        val mask = langs.fold(0) { bits, lang -> bits or mask(lang) }
        return if (mask == 0) KrustBridge.LANG_MASK_ALL else mask
    }

    /**
     * The languages written in while the keyboard is on [active], which comes first: it takes along
     * the others in the [together] mask only if it is one of them.
     */
    fun writtenWith(active: String, together: Int): List<String> {
        fun isTogether(lang: String) = mask(lang) and together != 0
        return if (isTogether(active)) listOf(active) + SUPPORTED.filter { it != active && isTogether(it) } else listOf(active)
    }

    /** Reads a stored list of codes; one that names no supported language stands for all of them. */
    internal fun parseSet(raw: String?): Set<String> =
        raw.orEmpty().split(',', '-').mapNotNullTo(LinkedHashSet(), ::supported).ifEmpty { ALL }
}
