package com.iannox.kibo.fonts

import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.Inflater
import kotlin.math.abs

/** One font, as the tables a TTF or OTF file is made of, wherever they come from. */
internal class FontFace(private val flavor: Int, private val tables: Map<String, ByteBuffer>) {
    /** What all its weights are called: "JetBrains Mono". */
    val family: String
    /** What it alone is called: "JetBrains Mono Medium". */
    val fullName: String
    private val weight: Int
    private val width: Int
    private val isItalic: Boolean
    private val os2 = tables["OS/2"]?.takeIf { it.limit() >= 78 }
    /** The weights a variable font goes through, null for any other. */
    private val weights: IntRange?

    init {
        val head = table("head", 54)
        table("cmap", 4)
        table("hhea", 36)
        // Tables that share their bytes could make a small file into an endless one.
        if (tables.values.sumOf { it.limit().toLong() } > MAX_SIZE) throw IOException("Too large a font")
        val names = names()
        family = names[16] ?: names[1] ?: names[4] ?: throw IOException("A font without a name")
        fullName = (names[16]?.let { "$it ${names[17].orEmpty()}" } ?: names[4] ?: family).trim().removeSuffix(" Regular")
        // Some old fonts count from 1 to 9.
        weight = os2?.unsigned(4)?.let { if (it < 10) it * 100 else it } ?: 400
        width = os2?.unsigned(6) ?: NORMAL_WIDTH
        isItalic = if (os2 != null) os2.unsigned(62) and 1 != 0 else head.unsigned(44) and 2 != 0
        weights = weights()
    }

    val isVariable get() = weights != null

    /** What it keeps in memory: the fonts of a collection share their file. */
    val held: Set<ByteArray> get() = tables.values.mapTo(HashSet()) { it.array() }

    /** How far it is from upright letters of the [wanted] weight. */
    fun distanceFrom(wanted: Int): Int {
        val off = weights?.let { wanted.coerceIn(it) - wanted } ?: (weight - wanted)
        return (if (isItalic) 100_000 else 0) + abs(width - NORMAL_WIDTH) * 10_000 + abs(off)
    }

    private fun table(name: String, atLeast: Int): ByteBuffer =
        tables[name]?.takeIf { it.limit() >= atLeast } ?: throw IOException("A font without its $name")

    /** By number: 1 and 16 for the family, 17 for its weight, 4 for both. */
    private fun names(): Map<Int, String> {
        val table = table("name", 6)
        val texts = table.unsigned(4)
        val found = HashMap<Int, Pair<Int, String>>()
        for (i in 0 until table.unsigned(2)) {
            val record = 6 + 12 * i
            val platform = table.unsigned(record)
            val id = table.unsigned(record + 6)
            if (id !in NAMES) continue
            val rank = when {
                platform != 3 -> 0
                table.unsigned(record + 4) != ENGLISH -> 1
                else -> 2
            }
            if (rank <= (found[id]?.first ?: -1)) continue
            val bytes = ByteArray(table.unsigned(record + 8))
            table.duplicate().apply { position(texts + table.unsigned(record + 10)) }.get(bytes)
            // Platform 1 is the Mac of old, whose letters past ASCII no family name needs.
            val text = String(bytes, if (platform == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE)
                .replace(UNPRINTABLE, "").trim().take(MAX_NAME)
            if (text.isNotEmpty()) found[id] = rank to text
        }
        return found.mapValues { it.value.second }
    }

    private fun weights(): IntRange? {
        val fvar = tables["fvar"]?.takeIf { it.limit() >= 16 } ?: return null
        val axes = fvar.unsigned(4)
        for (i in 0 until fvar.unsigned(8)) {
            val axis = axes + i * fvar.unsigned(10)
            // Its limits are in 65536ths.
            if (fvar.getInt(axis) != tag("wght")) continue
            val range = fvar.getInt(axis + 4) / 65536..fvar.getInt(axis + 12) / 65536
            if (range.isEmpty()) throw IOException("A font without weights")
            return range
        }
        return null
    }

    /**
     * As a file of its own, with the line it stands in made as tall as that of Android's own font and its
     * capitals in the middle of it: every font puts them elsewhere, and on a key some would be cut.
     */
    fun toFile(): ByteArray {
        val kept = (tables - UNWANTED).toSortedMap()
        val head = kept.edit("head")
        val em = head.unsigned(18)
        val capitals = os2?.takeIf { it.unsigned(0) >= 2 && it.limit() >= 90 }?.unsigned(88)?.takeIf { it in em / 4..em }
            ?: (em * USUAL_CAPITALS).toInt()
        val middle = capitals / 2 + em * CAPITALS_RISE
        val top = (middle + em * LINE / 2).toInt().toShort()
        val bottom = (middle - em * LINE / 2).toInt().toShort()
        head.putShort(38, bottom).putShort(42, top)
        kept.edit("hhea").putShort(4, top).putShort(6, bottom).putShort(8, 0)
        if (os2 != null) {
            kept.edit("OS/2").putShort(68, top).putShort(70, bottom).putShort(72, 0).putShort(74, top).putShort(76, (-bottom).toShort())
        }
        return assemble(kept)
    }

    /** A copy to write in, in the place of the one there. */
    private fun MutableMap<String, ByteBuffer>.edit(name: String): ByteBuffer =
        ByteBuffer.wrap(getValue(name).bytes()).also { this[name] = it }

    private fun assemble(tables: Map<String, ByteBuffer>): ByteArray {
        val size = tables.values.fold(12 + 16 * tables.size) { sum, table -> sum + padded(table.limit()) }
        val file = ByteBuffer.allocate(size)
        val power = 31 - Integer.numberOfLeadingZeros(tables.size)
        file.putInt(flavor).putShort(tables.size.toShort())
        file.putShort((16 shl power).toShort()).putShort(power.toShort()).putShort((16 * tables.size - (16 shl power)).toShort())
        var at = 12 + 16 * tables.size
        for ((name, table) in tables) {
            file.putInt(tag(name)).putInt(checksum(table)).putInt(at).putInt(table.limit())
            file.duplicate().apply { position(at) }.put(table.bytes())
            at += padded(table.limit())
        }
        return file.array()
    }

    companion object {
        private const val ENGLISH = 0x409
        private const val MAX_NAME = 60
        private val UNPRINTABLE = Regex("\\p{C}+")
        private val NAMES = setOf(1, 4, 16, 17)
        private const val NORMAL_WIDTH = 5

        // Of Roboto, which every line of text in Android was measured on, as parts of its size.
        private const val LINE = 1.327f
        private const val CAPITALS_RISE = 0.037f
        private const val USUAL_CAPITALS = 0.7f

        /** A signature that no longer holds, and what would put the old lines back. */
        private val UNWANTED = setOf("DSIG", "MVAR", "VDMX", "hdmx")

        const val TRUE_TYPE = 0x00010000
        private val FLAVORS = listOf(TRUE_TYPE, tag("OTTO"), tag("true"))
        private val COLLECTION = tag("ttcf")
        private val WOFF = tag("wOFF")
        private val WOFF2 = tag("wOF2")

        fun tag(name: String): Int = name.fold(0) { all, letter -> all shl 8 or letter.code }

        fun nameOf(tag: Int) = String(CharArray(4) { (tag ushr (24 - 8 * it) and 0xFF).toChar() })

        /** Whether a file that starts with [start] is a font [read] knows. */
        fun isFont(start: Int) = start in FLAVORS || start == COLLECTION || isForWeb(start)

        fun isForWeb(start: Int) = start == WOFF || start == WOFF2

        /** The fonts in [file]: one, or all those of a collection. Throws for what is not one, however broken. */
        fun read(file: ByteArray, brotliDictionary: () -> ByteArray = { throw IOException("Not a font for the web") }): List<FontFace> {
            val data = ByteBuffer.wrap(file)
            return when (data.getInt(0)) {
                COLLECTION -> List(data.getInt(8).also { if (it !in 1..MAX_FACES) throw IOException("Too many fonts") }) {
                    readTables(data, data.getInt(12 + 4 * it))
                }
                WOFF -> listOf(readWoff(data))
                WOFF2 -> listOf(Woff2(file, brotliDictionary()).read())
                else -> listOf(readTables(data, 0))
            }
        }

        private fun readTables(file: ByteBuffer, at: Int): FontFace {
            val flavor = file.getInt(at)
            val count = file.unsigned(at + 4)
            if (flavor !in FLAVORS || count > MAX_TABLES) throw IOException("Not a font")
            return FontFace(flavor, (0 until count).associate {
                val entry = at + 12 + 16 * it
                nameOf(file.getInt(entry)) to file.part(file.getInt(entry + 8), file.getInt(entry + 12))
            })
        }

        private fun readWoff(file: ByteBuffer): FontFace {
            var room = MAX_SIZE
            return FontFace(file.getInt(4), (0 until file.unsigned(12)).associate {
                val entry = 44 + 20 * it
                val packed = file.part(file.getInt(entry + 4), file.getInt(entry + 8))
                val size = file.getInt(entry + 12)
                if (size !in 0..room) throw IOException("Too large a font")
                room -= size
                nameOf(file.getInt(entry)) to if (packed.limit() < size) inflate(packed.bytes(), size) else packed
            })
        }

        private fun inflate(packed: ByteArray, size: Int): ByteBuffer {
            val inflater = Inflater()
            try {
                inflater.setInput(packed)
                val table = ByteArray(size)
                if (inflater.inflate(table) != size) throw IOException("Not a font")
                return ByteBuffer.wrap(table)
            } finally {
                inflater.end()
            }
        }

        const val MAX_SIZE = 40 * 1024 * 1024
        private const val MAX_FACES = 64
        private const val MAX_TABLES = 256
    }
}

internal fun ByteBuffer.unsigned(at: Int) = getShort(at).toInt() and 0xFFFF

internal fun ByteBuffer.part(from: Int, size: Int): ByteBuffer = duplicate().apply {
    // In this order the end never comes before the start.
    limit(Math.addExact(from, size))
    position(from)
}.slice()

internal fun ByteBuffer.bytes() = ByteArray(limit()).also { duplicate().apply { position(0) }.get(it) }

internal fun padded(size: Int) = (size + 3) and 3.inv()

private fun checksum(table: ByteBuffer): Int {
    val whole = ByteBuffer.wrap(table.bytes().copyOf(padded(table.limit())))
    var sum = 0
    while (whole.hasRemaining()) sum += whole.getInt()
    return sum
}
