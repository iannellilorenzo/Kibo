package com.iannox.kibo.emoji

import com.iannox.kibo.ui.SearchQuery

/** Names and keywords of every emoji in one language, from CLDR, folded for matching. */
internal class EmojiNames private constructor(
    private val emoji: List<String>,
    /** Those of each emoji, its name first. */
    private val terms: List<List<String>>,
    /** As CLDR writes them; skin tones have one too. */
    val names: Map<String, String>
) {
    // A word names an emoji when it is its name; failing that, when it is one of its keywords.
    private val exact = HashMap<String, String>().apply {
        for (i in emoji.indices) terms[i].firstOrNull()?.let { putIfAbsent(it, emoji[i]) }
        for (i in emoji.indices) terms[i].drop(1).forEach { putIfAbsent(it, emoji[i]) }
    }

    /** The emoji a whole [word] names. */
    fun of(word: String): String? = exact[SearchQuery.fold(word)]

    /** Emoji with a name or a keyword that starts with [query], folded: exact matches first, then in keyboard order. */
    fun search(query: String): List<String> = matches(query).sortedBy { it.rank }.map { emoji[it.at] }

    /**
     * As [search], but what is most likely meant comes first: the [used] ones, those people use most, then those
     * whose own name starts with [query], with the least left to write.
     */
    fun complete(query: String, used: List<String>): List<String> {
        val likely = (used + COMMON).distinct().withIndex().associate { (place, emoji) -> emoji to place }
        return matches(query).sortedWith(
            compareBy(
                { likely[emoji[it.at]].takeIf { _ -> it.rank < LATER_WORD } ?: likely.size },
                { terms[it.at].first().takeIf { name -> name.startsWith(query) }?.length ?: Int.MAX_VALUE },
                { it.rank }
            )
        ).map { emoji[it.at] }
    }

    private class Match(val at: Int, val rank: Int)

    private fun matches(query: String): List<Match> {
        val laterWord = " $query"
        return emoji.indices.mapNotNull { at ->
            val rank = terms[at].minOfOrNull { term ->
                when {
                    term == query -> 0
                    term.startsWith(query) -> 1
                    laterWord in term -> LATER_WORD
                    else -> NO_MATCH
                }
            } ?: NO_MATCH
            Match(at, rank).takeIf { rank < NO_MATCH }
        }
    }

    companion object {
        private const val LATER_WORD = 2
        private const val NO_MATCH = 3
        private const val LEAST_ASKED = 2

        /** The emoji written most around the world, by Unicode's count, most of all first. */
        private val COMMON = (
            "😂 ❤️ 🤣 👍 😭 🙏 😘 🥰 😍 😊 🎉 😁 💕 🥺 😅 🔥 ☺️ 🤦 🤷 🙄 😆 🤗 😉 🎂 " +
                "🤔 👏 🙂 😳 🥳 😎 👌 💜 😔 💪 ✨ 💖 👀 😋 😏 😢 👉 💗 😩 💯 🌹 💞 🎈 💙 " +
                "😃 😡 💐 😜 🙈 🤞 😄 🤤 🙌 🤪 😀 💋 💀 👇 💔 😌 💓 🤩 🙃 😬 😱 😴"
            ).split(' ')

        /** Reads [lines] of an emoji, its name and its keywords; only those [drawable] are offered. */
        fun read(lines: Sequence<String>, drawable: (String) -> Boolean): EmojiNames {
            val emoji = ArrayList<String>()
            val terms = ArrayList<List<String>>()
            val names = HashMap<String, String>()
            for (line in lines) {
                val cols = line.split('\t')
                if (cols.size != 3) continue
                // Skin tones are named for the tooltips, but never offered on their own.
                names[cols[0]] = cols[1]
                if (!drawable(cols[0])) continue
                emoji.add(cols[0])
                terms.add((listOf(cols[1]) + cols[2].split('|')).filter { it.isNotEmpty() }.map(SearchQuery::fold))
            }
            return EmojiNames(emoji, terms, names)
        }

        /** The start of an emoji's name [before] the cursor, asked for with a colon: "cuo" of "ciao :cuo". */
        fun askedAtEnd(before: String): String? {
            val name = before.takeLastWhile(Char::isLetter)
            // Shorter ones are smileys, ":D", and after a word or a number a colon is only a colon.
            if (name.length < LEAST_ASKED || !before.endsWith(":$name")) return null
            val last = before.getOrNull(before.length - name.length - 2)
            return name.takeIf { last == null || !last.isLetterOrDigit() && last !in "/:" }
        }
    }
}
