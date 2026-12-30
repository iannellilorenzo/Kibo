package com.iannox.kibo.emoji

import android.content.Context
import com.iannox.kibo.words.WordLists

/** Those the user gave to some emoji, in their default form, beside the names each has in every language. */
internal object EmojiWords : WordLists("emoji_words") {
    @Volatile
    private var read = emptyMap<String, List<String>>() to EmojiNames.given(emptyMap())

    /** As names to look an emoji up by, made again only once changed. */
    fun names(context: Context): EmojiNames {
        val words = written(context)
        read.let { (from, names) -> if (from == words) return names }
        return EmojiNames.given(words).also { read = words to it }
    }

    /** The emoji that what is [before] the cursor ends with a word of. */
    fun emojiFor(context: Context, before: String): String? = calledBy(context, before).firstOrNull()
}
