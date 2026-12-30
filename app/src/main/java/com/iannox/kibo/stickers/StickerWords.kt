package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.emoji.EmojiNames
import com.iannox.kibo.words.WordLists

/** Those that offer each of the [Stickers]. */
internal object StickerWords : WordLists("sticker_words") {
    /** The start of one, asked for with a colon as the names of emoji are: "mia" of "ciao :mia". */
    fun askedAtEnd(context: Context, before: String): String? =
        if (SuggestionSettings.STICKER_BY_NAME.get(context)) EmojiNames.askedAtEnd(before) else null
}
