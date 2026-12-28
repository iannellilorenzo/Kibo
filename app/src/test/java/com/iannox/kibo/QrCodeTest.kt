package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.MessageDigest

class QrCodeTest {
    private fun textOf(length: Int) = String(CharArray(length) { 'a' + (it * 7 + it / 5) % 26 })

    private fun QrCode.rows() = List(size) { y -> String(CharArray(size) { x -> if (isDark(x, y)) '1' else '0' }) }

    /** As many bytes as fit in each size: the codes of all of them are the same another encoder makes. */
    @Test
    fun everySizeIsAsTheStandardWants() {
        val full = listOf(
            14, 26, 42, 62, 84, 106, 122, 152, 180, 213, 251, 287, 331, 362, 412, 450, 504, 560, 624, 666, 711, 779, 857, 911, 997
        )
        val all = MessageDigest.getInstance("SHA-256")
        for ((i, length) in full.withIndex()) {
            val code = QrCode.of(textOf(length))!!
            assertEquals(21 + 4 * i, code.size)
            all.update(code.rows().joinToString("\n").toByteArray())
        }
        assertEquals("5f0b0055326a698d925027c2d6aa5d64b28de22282b68290a44fa369d01de6f0", all.digest().joinToString("") { "%02x".format(it) })
    }

    @Test
    fun aTextTakesTheSmallestThatHoldsIt() {
        assertEquals(21, QrCode.of("ciao")!!.size)
        assertEquals(25, QrCode.of(textOf(15))!!.size)
        assertEquals("letters may take more than a byte", 25, QrCode.of("è".repeat(8))!!.size)
        assertNotNull(QrCode.of(textOf(997)))
        assertNull(QrCode.of(textOf(998)))
    }

    @Test
    fun aNetworkKeepsItsSigns() {
        assertEquals("""WIFI:T:WPA;S:My \; \"home\";P:a\:b\\c\,d;;""", QrCode.wifi("""My ; "home"""", """a:b\c,d"""))
        assertEquals("WIFI:T:nopass;S:Bar;;", QrCode.wifi("Bar", ""))
    }
}
