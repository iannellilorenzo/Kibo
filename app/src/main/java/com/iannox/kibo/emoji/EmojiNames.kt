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
    // A word names an emoji when it is its name; failing that, when it is one of its keywords, the most used emoji first.
    private val exact = HashMap<String, String>().apply {
        for (i in emoji.indices) terms[i].firstOrNull()?.let { putIfAbsent(it, emoji[i]) }
        for (i in emoji.indices.sortedBy { PLACES[emoji[it]] ?: PLACES.size }) terms[i].drop(1).forEach { putIfAbsent(it, emoji[i]) }
    }

    /** The emoji a whole [word] names. */
    fun of(word: String): String? = exact[SearchQuery.fold(word)]

    /** Emoji with a name or a keyword that starts with [query], folded: exact matches first, then in keyboard order. */
    fun search(query: String): List<String> = matches(query).sortedBy { it.rank }.map { emoji[it.at] }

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

        /** The emoji written most around the world, about in the order of Unicode's count. */
        private val COMMON = (
            "😂 ❤️ 🤣 👍 😭 🙏 😘 🥰 😍 😊 🎉 😁 💕 🥺 😅 🔥 ☺️ 🤦 🤷 🙄 😆 🤗 😉 🎂 " +
                "🤔 👏 🙂 😳 🥳 😎 👌 💜 😔 💪 ✨ 💖 👀 😋 😏 😢 👉 💗 😩 💯 🌹 💞 🎈 💙 " +
                "😃 😡 💐 😜 🙈 🤞 😄 🤤 🙌 🤪 😀 💋 💀 👇 💔 😌 💓 🤩 🙃 😬 😱 😴 " +
                "💚 🖤 👑 🎁 🍀 💩 ✅ 🏆 ⭐ 🌈 ☕ 🍻 🍕 ⚽ 🚗 🏠 🐶"
            ).split(' ')
        private val PLACES = COMMON.withIndex().associate { (place, emoji) -> emoji to place }

        /**
         * Emoji with a name or a keyword that starts with [query], folded, in any of [languages]: those it names in full
         * come first, then the [used] ones, those people use most, and the ones with the least of their name left to write.
         * Before them all go those [chosen] for this name.
         * Of those only a keyword tells of, the plainest thing has the shortest name: an "auto" before a "police car".
         */
        fun complete(languages: List<EmojiNames>, query: String, used: List<String>, chosen: List<String> = emptyList()): List<String> {
            val likely = (used + COMMON).distinct().withIndex().associate { (place, emoji) -> emoji to place }
            val ranks = LinkedHashMap<String, Int>()
            val started = HashMap<String, Int>()
            for (language in languages) for (match in language.matches(query)) {
                val emoji = language.emoji[match.at]
                val name = language.terms[match.at].first()
                ranks.merge(emoji, match.rank, ::minOf)
                if (name.startsWith(query)) started.merge(emoji, name.length, ::minOf)
            }
            return ranks.keys.sortedWith(
                compareBy(
                    { chosen.indexOf(it).takeIf { at -> at >= 0 } ?: chosen.size },
                    { ranks[it] != 0 },
                    { likely[it].takeIf { _ -> ranks[it] != LATER_WORD } ?: likely.size },
                    { started[it] ?: Int.MAX_VALUE },
                    { ranks[it] },
                    { languages.minOf { language -> language.names[it]?.length ?: Int.MAX_VALUE } }
                )
            )
        }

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
                // "thumbsup" too: a name asked for with a colon ends at the first space.
                val joined = cols[1].replace(" ", "")
                terms.add((listOf(cols[1]) + cols[2].split('|') + joined).filter { it.isNotEmpty() }.distinct().map(SearchQuery::fold))
            }
            return EmojiNames(emoji, terms, names)
        }

        /** Those the user [gave][words] to some emoji. */
        fun given(words: Map<String, List<String>>) = EmojiNames(
            words.keys.toList(),
            words.values.map { some -> some.flatMap { listOf(it, it.replace(" ", "")) }.map(SearchQuery::fold).distinct() },
            names = emptyMap()
        )

        /** What goes before the rest for [query]: what the user gave that very word to, then those [chosen] for it, then what they gave a longer one to. */
        fun first(query: String, own: EmojiNames, chosen: List<String>): List<String> {
            val given = own.matches(query)
            val inFull = given.filter { it.rank == 0 }.map { own.emoji[it.at] }
            return (chosen + given.map { own.emoji[it.at] }).distinct().sortedBy { it !in inFull }
        }

        /** Of the emoji [named] before, the latest first, those for [query], or for more or less of the same name. */
        fun chosenFor(query: String, named: List<Pair<String, String>>): List<String> = named
            .filter { (name) -> name.startsWith(query) || query.startsWith(name) }
            .sortedBy { (name) -> name != query }
            .map { (_, emoji) -> emoji }
            .distinct()

        /** Whether [before] ends with a colon that asks for an emoji. After a word or a number it is only a colon. */
        fun isAsking(before: String): Boolean {
            val last = before.getOrNull(before.length - 2)
            return before.endsWith(':') && (last == null || !last.isLetterOrDigit() && last !in "/:")
        }

        /** The start of an emoji's name [before] the cursor, asked for with a colon: "cuo" of "ciao :cuo". */
        fun askedAtEnd(before: String): String? {
            val name = before.takeLastWhile(Char::isLetter)
            // Shorter ones are smileys, ":D".
            return name.takeIf { it.length >= LEAST_ASKED && isAsking(before.dropLast(it.length)) }
        }
    }
}
