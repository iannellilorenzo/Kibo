package com.iannox.kibo.writing

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern
import kotlin.concurrent.thread

/** Finds some words in a text, and what to put in their place. */
internal object TextFind {
    /** [exact] minds capitals, [whole] leaves out what is only a part of a longer word, [regex] reads the words as a pattern. */
    data class Options(val exact: Boolean = false, val whole: Boolean = false, val regex: Boolean = false)

    /** Something found, from [start] to [end]. [groups] are what the parts of a pattern took, the whole of it first. */
    data class Place(val start: Int, val end: Int, val groups: List<String> = emptyList())

    /** Where the [words] are in [text], none over the one before. Null if they are no pattern, or one that takes too long. */
    fun places(text: String, words: String, options: Options): List<Place>? = when {
        words.isEmpty() -> emptyList()
        options.regex -> inTime { matches(text, words, options) }
        else -> occurrences(text, words, options)
    }

    private fun occurrences(text: String, words: String, options: Options): List<Place> {
        val places = ArrayList<Place>()
        var from = 0
        while (true) {
            val at = text.indexOf(words, from, ignoreCase = !options.exact)
            if (at == -1) return places
            val fits = !options.whole || isEdge(text, at) && isEdge(text, at + words.length)
            if (fits) places += Place(at, at + words.length)
            from = at + if (fits) words.length else 1
        }
    }

    private fun matches(text: String, pattern: String, options: Options): List<Place> {
        val case = if (options.exact) 0 else Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        val flags = Pattern.MULTILINE or case
        var compiled = Pattern.compile(pattern, flags)
        // In the pattern itself, for "tea|teapot" to go on to its second word where the first is only a part.
        if (options.whole) compiled = Pattern.compile("$EDGE(?:$pattern)$EDGE", flags)
        val matcher = compiled.matcher(text)
        val places = ArrayList<Place>()
        while (matcher.find()) {
            // Of nothing at all ("x*") there is nothing to show.
            if (matcher.end() == matcher.start()) continue
            places += Place(matcher.start(), matcher.end(), (0..matcher.groupCount()).map { matcher.group(it).orEmpty() })
        }
        return places
    }

    /** Whether no word goes on through [at]. */
    private fun isEdge(text: String, at: Int) =
        at == 0 || at == text.length || !text[at - 1].isLetterOrDigit() || !text[at].isLetterOrDigit()

    /** What goes in the [place] of the [text] for this [replacement]. */
    fun put(text: String, place: Place, replacement: String, options: Options): String =
        if (options.regex) filled(replacement, place.groups)
        else fitting(text.substring(place.start, place.end), replacement, options)

    /** [replacement] with the capitals of the [found] words it takes the place of, unless they were to be minded. */
    private fun fitting(found: String, replacement: String, options: Options): String {
        val letters = found.filter(Char::isLetter)
        return when {
            options.exact || letters.isEmpty() || replacement.any(Char::isUpperCase) -> replacement
            letters.length > 1 && letters.all(Char::isUpperCase) -> replacement.uppercase()
            found[0].isUpperCase() -> replacement.replaceFirstChar(Char::uppercaseChar)
            else -> replacement
        }
    }

    /** [replacement] with the [groups] it names ("$1"), and the line breaks its field cannot hold ("\n"). */
    private fun filled(replacement: String, groups: List<String>): String = buildString {
        var i = 0
        while (i < replacement.length) {
            val sign = replacement[i]
            val next = replacement.getOrNull(i + 1)
            val meant = when {
                sign == '$' -> next?.digitToIntOrNull()?.let(groups::getOrNull)
                sign != '\\' -> null
                next == 'n' -> "\n"
                next == 't' -> "\t"
                next == '$' || next == '\\' -> next.toString()
                else -> null
            }
            append(meant ?: sign.toString())
            i += if (meant == null) 1 else 2
        }
    }

    /** What is between the first and the last of the [places], with the [replacement] in each. */
    fun replaced(text: String, places: List<Place>, replacement: String, options: Options): String = buildString {
        var from = places.first().start
        for (place in places) {
            append(text, from, place.start)
            append(put(text, place, replacement, options))
            from = place.end
        }
    }

    /**
     * What [search] finds, or null if it fails or is not done in [MAX_SEARCH_MS]: a pattern like "(a+)+b" may take
     * years, and Android has no way to stop it. It is left to itself then, and no other starts beside [MAX_SEARCHES].
     */
    internal fun <T> inTime(search: () -> T): T? {
        if (searches.incrementAndGet() > MAX_SEARCHES) {
            searches.decrementAndGet()
            return null
        }
        val task = FutureTask { try { search() } finally { searches.decrementAndGet() } }
        val worker = thread(isDaemon = true, name = "kibo-find") { task.run() }
        return try {
            task.get(MAX_SEARCH_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            worker.priority = Thread.MIN_PRIORITY
            null
        } catch (_: ExecutionException) {
            null
        }
    }

    /** [isEdge], for a pattern. */
    private const val EDGE = "(?:(?<![\\p{L}\\p{Nd}])|(?![\\p{L}\\p{Nd}]))"

    private val searches = AtomicInteger()
    private const val MAX_SEARCHES = 3
    private const val MAX_SEARCH_MS = 300L
}
