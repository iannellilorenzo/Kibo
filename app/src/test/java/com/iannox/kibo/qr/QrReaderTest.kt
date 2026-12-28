package com.iannox.kibo.qr

import com.iannox.kibo.pictures.Light
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrReaderTest {
    private fun textOf(length: Int) = String(CharArray(length) { 'a' + (it * 7 + it / 5) % 26 })

    /** [code] with modules of [module] pixels, turned around the middle of a square picture. */
    private fun shown(code: QrCode, module: Float, degrees: Int = 0, dark: Int = 20, light: Int = 240, noise: Int = 0): Light {
        val side = ((code.size + 8) * module * 1.5f).toInt()
        val turn = Math.toRadians(degrees.toDouble())
        val random = Random(7)
        return Light(side, side, ByteArray(side * side) { at ->
            val x = at % side + 0.5 - side / 2.0
            val y = at / side + 0.5 - side / 2.0
            val moduleX = Math.floor((x * cos(turn) + y * sin(turn)) / module + code.size / 2.0).toInt()
            val moduleY = Math.floor((y * cos(turn) - x * sin(turn)) / module + code.size / 2.0).toInt()
            val isDark = moduleX in 0 until code.size && moduleY in 0 until code.size && code.isDark(moduleX, moduleY)
            ((if (isDark) dark else light) + if (noise > 0) random.nextInt(-noise, noise + 1) else 0).coerceIn(0, 255).toByte()
        })
    }

    @Test
    fun readsWhatKiboWrites() {
        for (mending in listOf(QrMending.SOME, QrMending.MOST)) for (length in listOf(1, 20, 60, 130, 260, 400, 535)) {
            assertEquals(textOf(length), QrReader.read(shown(QrCode.of(textOf(length), mending)!!, 4f)))
        }
        assertEquals("perché 🙂", QrReader.read(shown(QrCode.of("perché 🙂")!!, 5f)))
    }

    @Test
    fun readsCodesTurnedAnyWay() {
        val code = QrCode.of("https://example.org/menu")!!
        for (degrees in 0 until 360 step 15) assertEquals("$degrees", "https://example.org/menu", QrReader.read(shown(code, 7f, degrees)))
    }

    @Test
    fun readsPaleGrainyAndInvertedCodes() {
        val code = QrCode.of(textOf(80))!!
        assertEquals(textOf(80), QrReader.read(shown(code, 6f, dark = 110, light = 190)))
        assertEquals(textOf(80), QrReader.read(shown(code, 8f, degrees = 20, noise = 40)))
        assertEquals(textOf(80), QrReader.read(shown(code, 6f, dark = 230, light = 15)))
    }

    private fun modules(code: QrCode) = BooleanArray(code.size * code.size) { code.isDark(it % code.size, it / code.size) }

    @Test
    fun mendsWhatIsCovered() {
        val code = QrCode.of(textOf(98), QrMending.MOST)!!
        val layout = QrLayout((code.size - 17) / 4)
        fun covered(side: Int) = modules(code).also {
            val from = (code.size - side) / 2
            for (y in from until from + side) for (x in from until from + side) it[y * code.size + x] = false
        }
        assertEquals(textOf(98), QrReader.read(layout, covered(code.coverable)))
        assertNull("nothing rather than something wrong", QrReader.read(layout, covered(code.size - 18)))
    }

    /** With every size told apart by its layout, a wrong one would leave codewords out of place. */
    @Test
    fun everySizeHasRoomForItsCodewords() {
        for (version in 1..QrLayout.VERSIONS) {
            val layout = QrLayout(version)
            val free = layout.fixed.count { !it }
            assertEquals("$version", QrLayout.codewords(version), free / 8)
            assertEquals("$version", QrLayout.codewords(version) * 8, layout.path.toSet().size)
            for (mending in QrMending.entries) {
                val inBlocks = (0 until QrLayout.codewords(version)).groupingBy { mending.blockOf(it, version) }.eachCount()
                assertEquals("$version $mending", mending.blocks(version), inBlocks.size)
                assertEquals("$version $mending", true, inBlocks.values.max() - inBlocks.values.min() <= 1)
            }
        }
    }

    @Test
    fun findsNothingWhereThereIsNone() {
        assertNull(QrReader.read(Light(600, 900, ByteArray(600 * 900) { -1 })))
        assertNull(QrReader.read(Light(600, 900, Random(3).nextBytes(600 * 900))))
        assertNull(QrReader.read(Light(4, 4, ByteArray(16))))
    }
}
