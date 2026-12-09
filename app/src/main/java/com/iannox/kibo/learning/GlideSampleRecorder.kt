package com.iannox.kibo.learning

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Keeps the user's real swipes, each labelled with the word they ended up keeping, so glide
 * decoding can be tuned to them on the device (Settings) or offline (`glide_eval_recorded_swipes`).
 * Only active while the user enables it; the file leaves the device only through an export.
 *
 * One tab-separated line per swipe:
 * `word  prev  trace_xs  trace_ys  key_chars  key_xs  key_ys  aspect`, coordinates normalized to
 * the keyboard view exactly as the decoder receives them, comma-separated; aspect is that view's
 * height over its width. Lines recorded before 0.29.2 have no aspect.
 */
object GlideSampleRecorder {

    class Trace(
        val xs: FloatArray,
        val ys: FloatArray,
        val keyChars: String,
        val keyXs: FloatArray,
        val keyYs: FloatArray,
        /** Height over width of the keyboard view the coordinates are fractions of; 0 if unknown. */
        val aspect: Float = 0f
    )

    private class Pending(val prevWord: String, var word: String, val trace: Trace)

    private const val FILE_NAME = "glide_samples.tsv"
    // A swipe takes 1-3 KB: this keeps the last few thousand.
    private const val MAX_BYTES = 6_000_000L

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kibo-glide-samples").apply { isDaemon = true }
    }

    // The label is known only once the user moves on: a pick from the suggestion bar replaces it,
    // deleting the word discards the sample.
    private var pending: Pending? = null

    fun begin(context: Context, prevWord: String, word: String, trace: Trace) {
        flush(context)
        pending = Pending(prevWord, word, trace)
    }

    fun relabel(word: String) {
        pending?.word = word
    }

    fun discard() {
        pending = null
    }

    fun flush(context: Context) {
        val sample = pending ?: return
        pending = null
        GlideTuner.onSwipeRecorded(context)
        val line = format(sample)
        val file = file(context)
        io.execute {
            try {
                file.appendText(line)
                trimIfNeeded(file)
            } catch (_: Exception) {
            }
        }
    }

    /** Read on the recorder's thread, so a deletion queued just before is already counted. */
    fun count(context: Context): Int = onRecorderThread(0) {
        val file = file(context)
        if (file.exists()) file.useLines { lines -> lines.count { it.isNotBlank() } } else 0
    }

    /** Recorded swipes per word, most recorded first. Call it off the main thread. */
    fun wordCounts(context: Context): List<Pair<String, Int>> = onRecorderThread(emptyList()) {
        val file = file(context)
        if (!file.exists()) return@onRecorderThread emptyList()
        file.useLines { lines ->
            lines.map { it.substringBefore('\t') }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        }.toList().sortedByDescending { it.second }
    }

    /** Every recorded line, for the on-device glide calibration. Call it off the main thread. */
    fun readAll(context: Context): String = onRecorderThread("") {
        val file = file(context)
        if (file.exists()) file.readText() else ""
    }

    /** One recorded swipe; [line] identifies it for [deleteSample]. */
    class Sample(val word: String, val prev: String, val trace: Trace, val line: String)

    /** The swipes recorded for [word], oldest first. Call it off the main thread. */
    fun samples(context: Context, word: String): List<Sample> = onRecorderThread(emptyList()) {
        val file = file(context)
        if (!file.exists()) return@onRecorderThread emptyList()
        val prefix = word.lowercase(Locale.ROOT) + "\t"
        file.useLines { lines -> lines.filter { it.startsWith(prefix) }.mapNotNull(::parse).toList() }
    }

    fun deleteSample(context: Context, sample: Sample) = rewrite(context, listOf(sample.line to null))

    /** Files [samples] under [word] instead, as when they were kept under a word the user did not mean. */
    fun relabelSamples(context: Context, samples: List<Sample>, word: String): List<Sample> {
        val clean = word.lowercase(Locale.ROOT)
        val moved = samples.map { Sample(clean, it.prev, it.trace, clean + it.line.substring(it.line.indexOf('\t'))) }
        rewrite(context, samples.zip(moved) { from, to -> from.line to to.line })
        return moved
    }

    // One rewrite of the file for the lot: it runs to megabytes. A null replacement deletes.
    // Identical lines are still separate swipes, so each change takes a single occurrence.
    private fun rewrite(context: Context, changes: List<Pair<String, String?>>) {
        val file = file(context)
        io.execute {
            try {
                if (!file.exists()) return@execute
                val pending = changes.groupByTo(HashMap(), { it.first }, { it.second })
                val lines = file.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
                    val replacements = pending[line]
                    if (replacements.isNullOrEmpty()) line else replacements.removeAt(0)
                }
                file.writeText(if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n"))
            } catch (_: Exception) {
            }
        }
    }

    private fun parse(line: String): Sample? {
        val cols = line.split('\t')
        if (cols.size != 7 && cols.size != 8) return null
        fun floats(col: String): FloatArray? = col.split(',').map { it.toFloatOrNull() ?: return null }.toFloatArray()
        val xs = floats(cols[2]) ?: return null
        val ys = floats(cols[3]) ?: return null
        val keyXs = floats(cols[5]) ?: return null
        val keyYs = floats(cols[6]) ?: return null
        if (xs.size != ys.size || xs.size < 2) return null
        val aspect = cols.getOrNull(7)?.toFloatOrNull() ?: 0f
        return Sample(cols[0], cols[1], Trace(xs, ys, cols[4], keyXs, keyYs, aspect), line)
    }

    // An unreadable file reads as empty, like the appends that swallow their errors.
    private fun <T> onRecorderThread(fallback: T, read: () -> T): T =
        try { io.submit<T>(read).get() } catch (_: Exception) { fallback }

    /** Drops the swipes kept for [words], as when one was labelled with a word the user did not mean. */
    fun deleteWords(context: Context, words: Collection<String>) {
        val drop = words.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        if (pending?.word?.lowercase(Locale.ROOT) in drop) pending = null
        val file = file(context)
        io.execute {
            try {
                if (!file.exists()) return@execute
                val kept = file.readLines().filter { it.isNotBlank() && it.substringBefore('\t') !in drop }
                file.writeText(if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n"))
            } catch (_: Exception) {
            }
        }
    }

    fun exportTo(context: Context, out: OutputStream) {
        val file = file(context)
        if (file.exists()) file.inputStream().use { it.copyTo(out) }
    }

    fun clear(context: Context) {
        pending = null
        val file = file(context)
        io.execute { file.delete() }
    }

    private fun file(context: Context) =
        File(context.createDeviceProtectedStorageContext().filesDir, FILE_NAME)

    private fun format(s: Pending): String {
        val t = s.trace
        return listOf(
            s.word.lowercase(Locale.ROOT),
            s.prevWord,
            t.xs.csv(),
            t.ys.csv(),
            t.keyChars,
            t.keyXs.csv(),
            t.keyYs.csv(),
            String.format(Locale.ROOT, "%.4f", t.aspect)
        ).joinToString("\t", postfix = "\n")
    }

    private fun FloatArray.csv() = joinToString(",") { String.format(Locale.ROOT, "%.4f", it) }

    // Cutting a third at once keeps rewrites rare instead of trimming on every append.
    private fun trimIfNeeded(file: File) {
        if (file.length() <= MAX_BYTES) return
        val lines = file.readLines()
        file.writeText(lines.takeLast(lines.size * 2 / 3).joinToString("\n", postfix = "\n"))
    }
}
