package com.iannox.kibo.learning

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Keeps the user's real swipes, each labelled with the word they ended up keeping, so the glide
 * weights can be tuned offline on real traces (`glide_eval_recorded_swipes` in krust-engine).
 * Only active while the user enables it; the file leaves the device only through an export.
 *
 * One tab-separated line per swipe:
 * `word  prev  trace_xs  trace_ys  key_chars  key_xs  key_ys`, coordinates normalized to the
 * keyboard view exactly as the decoder receives them, comma-separated.
 */
object GlideSampleRecorder {

    class Trace(
        val xs: FloatArray,
        val ys: FloatArray,
        val keyChars: String,
        val keyXs: FloatArray,
        val keyYs: FloatArray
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

    fun count(context: Context): Int {
        val file = file(context)
        return if (file.exists()) file.useLines { lines -> lines.count { it.isNotBlank() } } else 0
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
            t.keyYs.csv()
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
