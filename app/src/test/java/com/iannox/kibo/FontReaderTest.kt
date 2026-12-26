package com.iannox.kibo

import com.iannox.kibo.fonts.FontFace
import com.iannox.kibo.fonts.FontReader
import com.iannox.kibo.fonts.part
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FontReaderTest {
    private val dictionary = { File("src/main/res/raw/brotli_dictionary.bin").readBytes() }

    private fun file(name: String) = javaClass.getResourceAsStream("/fonts/$name")!!.readBytes()

    private fun read(bytes: ByteArray) = FontReader(dictionary).read(ByteArrayInputStream(bytes))

    private fun face(name: String) = FontFace.read(file(name), dictionary).single().toFile()

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
    }.toByteArray()

    private fun tar(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        for ((name, bytes) in files) {
            val header = ByteArray(512)
            name.toByteArray().copyInto(header)
            "%011o".format(bytes.size).toByteArray().copyInto(header, 124)
            header[156] = '0'.code.toByte()
            "ustar".toByteArray().copyInto(header, 257)
            out.write(header)
            out.write(bytes)
            out.write(ByteArray((512 - bytes.size % 512) % 512))
        }
        out.write(ByteArray(1024))
    }.toByteArray()

    private fun tables(file: ByteArray): Map<String, ByteBuffer> {
        val data = ByteBuffer.wrap(file)
        return (0 until data.getShort(4)).associate {
            val at = 12 + 16 * it
            FontFace.nameOf(data.getInt(at)) to data.part(data.getInt(at + 8), data.getInt(at + 12))
        }
    }

    @Test
    fun aFontAloneIsCalledByItsFullName() {
        val font = read(file("500.ttf")).single()
        assertEquals("Kibo Test Medium", font.name)
        assertEquals(1, font.files.files.size)
        assertEquals("Kibo Test", read(file("400.ttf")).single().name)
    }

    @Test
    fun aVariableFontIsOneFileForEveryWeight() {
        val font = read(file("variable.ttf")).single()
        assertTrue(font.files.isVariable)
        assertEquals("Kibo Variable", font.name)
        assertEquals(1, font.files.files.size)
    }

    @Test
    fun anArchiveGivesTheWeightsClosestToTheKeys() {
        val files = arrayOf(
            "ttf/Regular.ttf" to file("400.ttf"), "ttf/Bold.ttf" to file("700.ttf"), "ttf/Medium.ttf" to file("500.ttf"), "OFL.txt" to "License".toByteArray()
        )
        val expected = listOf(face("500.ttf"), face("700.ttf"))
        val gzipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(tar(*files)) } }.toByteArray()
        for (archive in listOf(zip(*files), tar(*files), gzipped, zip("inside.zip" to zip(*files)))) {
            val font = read(archive).single()
            assertEquals("Kibo Test", font.name)
            assertFalse(font.files.isVariable)
            assertEquals(2, font.files.files.size)
            for ((there, here) in expected.zip(font.files.files)) assertArrayEquals(there, here)
        }
    }

    @Test
    fun everyFamilyOfAnArchiveIsThereToPick() {
        val archive = zip("b.ttf" to file("variable.ttf"), "a.ttf" to file("400.ttf"), "__MACOSX/._a.ttf" to file("700.ttf"))
        assertEquals(listOf("Kibo Test", "Kibo Variable"), read(archive).map { it.name })
    }

    @Test
    fun aCollectionHoldsManyFonts() {
        val font = read(file("two.ttc")).single()
        assertEquals("Kibo Test", font.name)
        assertEquals(tables(face("700.ttf"))["glyf"], tables(font.files.files[1])["glyf"])
    }

    @Test
    fun fontsForTheWebAreTheSameOnceUnpacked() {
        val original = tables(face("500.ttf"))
        for (name in listOf("500.woff", "500.woff2")) {
            val unpacked = tables(read(file(name)).single().files.files.single())
            assertEquals(original.keys, unpacked.keys)
            // WOFF2 writes the outlines its own way: what they are made of is compared below.
            for (table in original.keys - if (name == "500.woff2") setOf("glyf", "loca", "head") else emptySet()) {
                assertEquals(table, original[table], unpacked[table])
            }
        }
    }

    @Test
    fun outlinesTakenApartArePutBackTogether() {
        val tables = tables(read(file("500.woff2")).single().files.files.single())
        val places = tables.getValue("loca")
        val head = tables.getValue("head")
        assertEquals("long places", 1, head.getShort(50).toInt())
        fun glyph(i: Int) = tables.getValue("glyf").part(places.getInt(4 * i), places.getInt(4 * i + 4) - places.getInt(4 * i))
        assertEquals("no outline", 0, glyph(0).limit())
        val capital = glyph(1)
        assertEquals(listOf(2, 80, 0, 500, 700), List(5) { capital.getShort(2 * it).toInt() })
        assertEquals("made of others", -1, glyph(3).getShort(0).toInt())
        // A point far away, which takes the longest kind of move.
        assertEquals(listOf(1, 200, 600, 1500, 7000), List(5) { glyph(4).getShort(2 * it).toInt() })
    }

    @Test
    fun capitalsAreInTheMiddleOfALineAsTallAsAndroids() {
        val tables = tables(face("400.ttf"))
        val top = tables.getValue("hhea").getShort(4).toInt()
        val bottom = tables.getValue("hhea").getShort(6).toInt()
        assertEquals(1327, top - bottom, 2)
        assertEquals(350 + 37, (top + bottom) / 2, 2)
        assertEquals(top, tables.getValue("OS/2").getShort(68).toInt())
        assertEquals(top, tables.getValue("head").getShort(42).toInt())
    }

    private fun assertEquals(expected: Int, actual: Int, off: Int) = assertTrue("$actual, not $expected", actual in expected - off..expected + off)

    @Test
    fun whatIsNotAFontGivesNone() {
        assertTrue(read("Just some text, long enough to be looked at".toByteArray()).isEmpty())
        assertTrue(read(ByteArray(0)).isEmpty())
        assertTrue(read(zip("readme.txt" to "nothing here".toByteArray())).isEmpty())
        for ((start, unknown) in listOf("Rar!\u001A\u0007" to true, "7z\u00BC\u00AF\u0027\u001C" to true, "hello" to false)) {
            val reader = FontReader(dictionary)
            assertTrue(reader.read(ByteArrayInputStream(start.toByteArray(Charsets.ISO_8859_1))).isEmpty())
            assertEquals(unknown, reader.isUnknownArchive)
        }
    }

    /** [file] with its table [name] at [place] in the file handed to [edit]. */
    private fun edited(file: ByteArray, name: String, edit: ByteBuffer.(entry: Int, place: Int) -> Unit): ByteArray {
        val data = ByteBuffer.wrap(file.copyOf())
        val entry = (0 until data.getShort(4)).map { 12 + 16 * it }.first { FontFace.nameOf(data.getInt(it)) == name }
        data.edit(entry, data.getInt(entry + 8))
        return data.array()
    }

    @Test
    fun aBrokenFontLeavesTheOthersOfItsArchive() {
        val noLines = edited(file("variable.ttf"), "hhea") { entry, _ -> putInt(entry, FontFace.tag("none")) }
        assertEquals(listOf("Kibo Test"), read(zip("broken.ttf" to noLines, "good.ttf" to file("400.ttf"))).map { it.name })

        val lightestIsHeaviest = edited(file("variable.ttf"), "fvar") { _, place -> putInt(place + getShort(place + 4) + 4, 2000 * 65536) }
        val archive = zip("1.ttf" to lightestIsHeaviest, "2.ttf" to lightestIsHeaviest, "good.ttf" to file("400.ttf"))
        assertEquals(listOf("Kibo Test"), read(archive).map { it.name })
    }

    @Test
    fun namesInAnOldAlphabetDoNotSpoilAnArchive() {
        val archive = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out, Charsets.ISO_8859_1).use { zip ->
                zip.putNextEntry(ZipEntry("Caf\u00E9.ttf"))
                zip.write(file("400.ttf"))
            }
        }.toByteArray()
        assertEquals("Kibo Test", read(archive).single().name)
    }

    @Test
    fun aFontCannotSayItTakesLessThanNothing() {
        // Room won that way would let the next table take up all the memory.
        val font = file("500.woff").also { ByteBuffer.wrap(it).putInt(44 + 12, -1) }
        assertTrue(read(font).isEmpty())
    }

    @Test
    fun aBrokenFileNeverDoesMoreThanGiveNothing() {
        for (name in listOf("500.ttf", "500.woff", "500.woff2", "two.ttc")) {
            val whole = file(name)
            for (at in whole.indices step 7) {
                val broken = whole.copyOf().also { it[at] = (it[at].toInt() xor 0xFF).toByte() }
                try {
                    read(broken)
                    read(whole.copyOf(at))
                } catch (_: IOException) {
                    // Told to the user as a file with no font.
                }
            }
        }
    }
}
