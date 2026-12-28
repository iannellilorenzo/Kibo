package com.iannox.kibo.writing

/** Bold, italic and strikethrough in the apps that read them from marks around the text. */
internal object TextFormat {
    enum class Style { BOLD, ITALIC, STRIKETHROUGH }

    /** The marks an app reads, by [Style]. */
    class Marks(vararg val of: String) {
        /** Longest first: "**" is not "*" twice. */
        val longestFirst = of.sortedByDescending { it.length }
    }

    private val WHATSAPP = Marks("*", "_", "~")
    private val TELEGRAM = Marks("**", "__", "~~")
    private val MARKDOWN = Marks("**", "*", "~~")

    private val MARKS_BY_APP = mapOf(
        "com.whatsapp" to WHATSAPP,
        "com.whatsapp.w4b" to WHATSAPP,
        "com.Slack" to WHATSAPP,
        "org.telegram.messenger" to TELEGRAM,
        "org.telegram.messenger.web" to TELEGRAM,
        "org.telegram.plus" to TELEGRAM,
        "org.thunderdog.challegram" to TELEGRAM,
        "com.discord" to MARKDOWN,
        "com.github.android" to MARKDOWN,
        "com.mattermost.rn" to MARKDOWN,
        "com.reddit.frontpage" to MARKDOWN,
        "im.vector.app" to MARKDOWN,
        "io.element.android.x" to MARKDOWN,
        "md.obsidian" to MARKDOWN
    )

    /** Null for an app that would show the marks as they are. */
    fun marksOf(app: String?): Marks? = MARKS_BY_APP[app]

    /** [text] takes the place of the selection and of [outside] characters on either side of it. */
    class Edit(val outside: Int, val text: String)

    /**
     * Gives [selected] the [style], or takes it away if it has it. Marks right outside the selection
     * count as its own: a word picked with two taps comes without them.
     */
    fun toggle(before: String, selected: String, after: String, marks: Marks, style: Style): Edit? {
        if (selected.isBlank()) return null
        var inside = selected
        val worn = ArrayList<String>()
        while (true) {
            val mark = marks.longestFirst.firstOrNull { it !in worn && inside.isWrappedIn(it) } ?: break
            worn += mark
            inside = inside.substring(mark.length, inside.length - mark.length)
        }
        var outside = 0
        while (true) {
            val left = before.dropLast(outside)
            val right = after.drop(outside)
            val mark = marks.longestFirst.firstOrNull { it !in worn && left.endsWith(it) && right.startsWith(it) } ?: break
            worn.add(0, mark)
            outside += mark.length
        }
        val mark = marks.of[style.ordinal]
        if (mark in worn) worn -= mark else worn.add(0, mark)
        // A mark means nothing beside a space, nor to the end of another line.
        val text = inside.split('\n').joinToString("\n") { line ->
            val words = line.trim()
            if (words.isEmpty()) return@joinToString line
            val start = line.indexOf(words)
            line.take(start) + worn.joinToString("") + words + worn.asReversed().joinToString("") + line.drop(start + words.length)
        }
        return Edit(outside, text)
    }

    // "*one* and *two*" is two words in bold, not a sentence.
    private fun String.isWrappedIn(mark: String): Boolean =
        length > mark.length * 2 && startsWith(mark) && endsWith(mark) && mark !in trim(mark[0])
}
