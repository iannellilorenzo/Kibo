package com.iannox.kibo

import android.content.Intent
import android.net.Uri

/** Something to do with what a clip has in it, other than pasting it. */
internal data class ClipAction(val kind: Kind, val target: String) {
    enum class Kind(val label: Int) {
        OPEN(R.string.clip_open),
        CALL(R.string.clip_call),
        WRITE(R.string.clip_write),
        MAP(R.string.clip_map)
    }

    /** What its button says of it: of a link, where it really goes. */
    val shown: String get() = if (kind == Kind.OPEN) CleanLinks.hostOf(target).removePrefix("www.") else target

    fun intent(): Intent = when (kind) {
        Kind.OPEN -> Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in target) target else "https://$target"))
        // The number is only written: calling is up to the user.
        Kind.CALL -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", target, null))
        Kind.WRITE -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", target, null))
        Kind.MAP -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(target)))
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        /** More would leave no room for the rest of the card. */
        private const val MOST = 3

        fun of(text: String): List<ClipAction> {
            val pieces = ClipPieces.find(text).mapNotNull {
                when (it.kind) {
                    ClipPieces.Kind.LINK -> ClipAction(Kind.OPEN, it.text)
                    ClipPieces.Kind.EMAIL -> ClipAction(Kind.WRITE, it.text)
                    ClipPieces.Kind.PHONE -> ClipAction(Kind.CALL, it.text)
                    ClipPieces.Kind.OTHER -> null
                }
            }
            return (pieces + listOfNotNull(Addresses.find(text)?.let { ClipAction(Kind.MAP, it) })).distinct().take(MOST)
        }
    }
}

/** Finds a street address by how it is written in Italian or in English. */
internal object Addresses {
    private const val MAX_CHARS_READ = 4_000
    private const val NAME = "\\p{Lu}[\\p{L}'’.]*"
    // "S. Donato", but not the start of the next sentence.
    private const val CITY_NAME = "\\p{Lu}(?:[\\p{L}'’]+|\\.)"
    private const val CITY = "$CITY_NAME(?: $CITY_NAME){0,2}(?: \\([A-Z]{2}\\))?"
    private const val LINKING = "(?:(?:di|da|de|dei|del|della|delle|degli|dello|e) |d['’]|dell['’])*"

    // "Via Mario" may be how something was sent: a number, a postal code or a city makes it a place.
    private val ITALIAN = Regex(
        "(?<!\\p{L})(?i:via|viale|v\\.le|piazza|p\\.zza|piazzale|piazzetta|corso|c\\.so|largo|vicolo|strada|contrada|lungomare|lungotevere|lungarno) " +
            "(?:\\d{1,2}°? )?$LINKING$NAME(?: $LINKING$NAME){0,5}" +
            "(?:(?:,? ?(?:n\\.? ?)?\\d{1,4}(?: ?/ ?\\w|[a-zA-Z])?(?![\\p{L}\\d]))(?:(?:,| -)?\\s\\d{5} $CITY|, $CITY)?|(?:,| -)?\\s\\d{5} $CITY|, $CITY)"
    )
    private val ENGLISH = Regex(
        "(?<![\\p{L}\\d.,])\\d{1,5}[A-Za-z]? (?:(?:$NAME|\\d{1,3}(?:st|nd|rd|th)) ){1,4}" +
            "(?:Street|St|Road|Rd|Avenue|Ave|Boulevard|Blvd|Lane|Ln|Drive|Dr|Square|Sq|Court|Ct|Place|Pl|Way|Highway|Hwy)(?!\\p{L})\\.?" +
            "(?:,\\s[\\p{Lu}\\d][\\p{L}\\d'’]+(?: [\\p{Lu}\\d][\\p{L}\\d'’]+){0,2}){0,3}"
    )

    fun find(text: String): String? {
        val start = text.take(MAX_CHARS_READ)
        return (ITALIAN.find(start) ?: ENGLISH.find(start))?.value?.replace(Regex("\\s+"), " ")
    }
}
