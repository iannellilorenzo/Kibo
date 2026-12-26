package com.iannox.kibo.fonts

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Finds the fonts in a file: TTF, OTF, their collections, WOFF and WOFF2, by themselves or in the ZIP
 * and TAR archives they are handed out in. What a file is comes from what is in it, not from its name.
 * [brotliDictionary] is read for a WOFF2 only.
 */
internal class FontReader(private val brotliDictionary: () -> ByteArray) {
    /** A family found, with the fonts the keyboard writes with: [files] are made for the one picked only. */
    class Family(val name: String, files: Lazy<FontFiles>) {
        constructor(name: String, files: FontFiles) : this(name, lazyOf(files))

        val files by files
    }

    /** The best so far of a family: one for letters and a heavier one for labels, maybe the same. */
    private class Best(var letters: FontFace, var labels: FontFace, var count: Int = 1)

    private val families = LinkedHashMap<String, Best>()
    private val forWeb = ArrayList<ByteArray>()

    /** The file is an archive of a kind that is not read. */
    var isUnknownArchive = false
        private set

    fun read(input: InputStream): List<Family> {
        try {
            readFile(input.buffered(), depth = 0)
        } catch (e: Exception) {
            // What came before the damage may do.
            if (families.isEmpty() && forWeb.isEmpty()) throw IOException("Not read to the end", e)
        }
        // An archive has these beside the same fonts for computers, which take no unpacking.
        if (families.isEmpty()) forWeb.forEach(::add)
        return families.map { (name, best) ->
            Family(if (best.count == 1 && !best.letters.isVariable) best.letters.fullName else name, lazy { best.files() })
        }.sortedBy { it.name.lowercase() }
    }

    private fun Best.files() = when {
        letters.isVariable -> FontFiles(listOf(letters.toFile()), isVariable = true)
        letters === labels -> FontFiles(listOf(letters.toFile()), isVariable = false)
        else -> FontFiles(listOf(letters.toFile(), labels.toFile()), isVariable = false)
    }

    private fun readFile(input: BufferedInputStream, depth: Int) {
        val start = input.peek(TAR_MARK_AT + TAR_MARK.length)
        if (start.size < 4) return
        val first = ByteBuffer.wrap(start).getInt(0)
        when {
            FontFace.isForWeb(first) -> readWhole(input)?.let {
                if (forWeb.size < MAX_FOR_WEB && sizeOf(forWeb) + it.size <= MAX_HELD) forWeb.add(it)
            }
            FontFace.isFont(first) -> readWhole(input)?.let(::add)
            depth > MAX_DEPTH -> Unit
            // Many a ZIP has names that are not UTF-8, which it would not go past.
            first == ZIP -> readZip(ZipInputStream(input, Charsets.ISO_8859_1), depth)
            first ushr 16 == GZIP -> readFile(GZIPInputStream(input).buffered(), depth + 1)
            start.size == TAR_MARK_AT + TAR_MARK.length && start.text(TAR_MARK_AT, TAR_MARK.length) == TAR_MARK -> readTar(input, depth)
            depth == 0 && (first == RAR || first == SEVEN_ZIP || first == XZ || first ushr 8 == BZIP2) -> isUnknownArchive = true
        }
    }

    private fun readZip(zip: ZipInputStream, depth: Int) {
        while (true) {
            val entry = zip.nextEntry ?: return
            // A Mac leaves a file about each font there, under the font's own name.
            if (!entry.isDirectory && !entry.name.startsWith("__MACOSX/")) readFile(zip.buffered(), depth + 1)
        }
    }

    private fun readTar(tar: InputStream, depth: Int) {
        val header = ByteArray(TAR_BLOCK)
        while (tar.readUpTo(header) == TAR_BLOCK && header[0] != 0.toByte()) {
            val size = header.text(124, 12).trim { it <= ' ' }.toLongOrNull(8) ?: return
            val content = Limited(tar, size)
            // '0' for a file: the others are folders, links and longer names.
            if (header[156] == '0'.code.toByte() || header[156] == 0.toByte()) readFile(content.buffered(), depth + 1)
            content.skipRest()
            Limited(tar, (TAR_BLOCK - size % TAR_BLOCK) % TAR_BLOCK).skipRest()
        }
    }

    private fun add(file: ByteArray) {
        val faces = try {
            FontFace.read(file, brotliDictionary)
        } catch (_: Exception) {
            // Broken in any way a file can be: another one may not.
            return
        }
        val held = (families.values.flatMap { listOf(it.letters, it.labels) } + faces).flatMapTo(HashSet()) { it.held }
        if (sizeOf(held) > MAX_HELD) return
        for (face in faces) {
            val best = families[face.family]
            if (best == null) {
                if (families.size < MAX_FAMILIES) families[face.family] = Best(face, face)
                continue
            }
            best.count++
            if (face.distanceFrom(LETTERS_WEIGHT) < best.letters.distanceFrom(LETTERS_WEIGHT)) best.letters = face
            if (face.distanceFrom(LABELS_WEIGHT) < best.labels.distanceFrom(LABELS_WEIGHT)) best.labels = face
        }
    }

    private fun sizeOf(files: Collection<ByteArray>) = files.sumOf { it.size.toLong() }

    private fun readWhole(input: InputStream): ByteArray? {
        val file = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(chunk)
            if (count == -1) return file.toByteArray()
            if (file.size() + count > FontFace.MAX_SIZE) return null
            file.write(chunk, 0, count)
        }
    }

    private fun BufferedInputStream.peek(size: Int): ByteArray {
        mark(size)
        val start = ByteArray(size)
        val read = readUpTo(start)
        reset()
        return start.copyOf(read)
    }

    /** Fills [into] unless the input ends before. Returns how much of it is filled. */
    private fun InputStream.readUpTo(into: ByteArray): Int {
        var read = 0
        while (read < into.size) {
            val count = read(into, read, into.size - read)
            if (count == -1) break
            read += count
        }
        return read
    }

    private fun ByteArray.text(from: Int, size: Int) = String(this, from, size, Charsets.ISO_8859_1).substringBefore('\u0000')

    /** The next [left] bytes of [input], as if there were no more. */
    private class Limited(private val input: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else input.read().also { if (it == -1) left = 0 else left-- }

        override fun read(into: ByteArray, offset: Int, length: Int): Int {
            if (left <= 0) return -1
            val count = input.read(into, offset, minOf(length.toLong(), left).toInt())
            if (count == -1) left = 0 else left -= count
            return count
        }

        fun skipRest() {
            val chunk = ByteArray(8 * 1024)
            while (read(chunk, 0, chunk.size) != -1) Unit
        }
    }

    companion object {
        const val LETTERS_WEIGHT = 500
        const val LABELS_WEIGHT = 600

        private const val ZIP = 0x504B0304
        private const val GZIP = 0x1F8B
        private const val BZIP2 = 0x425A68
        private const val RAR = 0x52617221
        private const val SEVEN_ZIP = 0x377ABCAF
        private const val XZ = 0xFD377A58.toInt()
        private const val TAR_BLOCK = 512
        private const val TAR_MARK_AT = 257
        private const val TAR_MARK = "ustar"
        private const val MAX_DEPTH = 3
        private const val MAX_FAMILIES = 40
        private const val MAX_FOR_WEB = 100
        /** The most bytes of fonts kept while reading: an app has 256 MB of memory on many phones. */
        private const val MAX_HELD = 64 * 1024 * 1024
    }
}

/** A font as the keyboard keeps it: one variable file, or one for letters and maybe one for labels. */
internal class FontFiles(val files: List<ByteArray>, val isVariable: Boolean)
