package com.iannox.kibo.emoji

import android.content.Context
import com.iannox.kibo.words.WordLists

/** Those the user gave to some emoji, in their default form, or to several in a row, beside the names each has in every language. */
internal object EmojiWords : WordLists("emoji_words") {
    @Volatile
    private var read = emptyMap<String, List<String>>() to EmojiNames.given(emptyMap())

    /** As names to look an emoji up by, made again only once changed. */
    fun names(context: Context): EmojiNames {
        val words = written(context)
        read.let { (from, names) -> if (from == words) return names }
        return EmojiNames.given(words).also { read = words to it }
    }

    /** What was said of [old] is now said of [new]. */
    fun move(context: Context, old: String, new: String) {
        val words = of(context, old).ifEmpty { return }
        val base = if (EmojiFavorites.isSeveral(new)) new else EmojiData.formsOf(context, new)[0]
        set(context, mapOf(old to emptyList(), base to of(context, base) + words))
    }

    /** The user picked [emoji], in any tone, from those the end of what is [before] the cursor offered. */
    fun onPicked(context: Context, before: String, emoji: String) {
        val called = calledBy(context, before)
        // One alone has no other to go before.
        if (called.size < 2) return
        val word = callingWord(context, before) ?: return
        val base = EmojiData.formsOf(context, emoji)[0]
        if (base in called) EmojiPicks.record(context, word, base)
    }

    /** The emoji for the [word] that ends what is [before] the cursor, in their tones: all those the user gave it to, or else the one [languages] know it by. */
    fun emojiFor(context: Context, word: String, before: String, languages: List<String>): List<String> {
        val given = callingWord(context, before)?.let { EmojiPicks.sorted(context, it, calledBy(context, before)) }
        val emoji = given ?: listOfNotNull(languages.firstNotNullOfOrNull { EmojiData.emojiFor(context, it, word) })
        return emoji.map { EmojiData.toned(context, it) }
    }
}
