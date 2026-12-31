package com.iannox.kibo.stickers.whatsapp

import com.iannox.kibo.FakeContext
import com.iannox.kibo.stickers.AnimatedWebp
import com.iannox.kibo.stickers.WebpFrame
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WhatsAppPackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun number(value: Int) = ByteArray(4) { (value shr (8 * (3 - it))).toByte() }
    private fun box(name: String, content: ByteArray) = number(content.size + 8) + name.toByteArray() + content

    private fun chunk(name: String, size: Int) =
        name.toByteArray() + byteArrayOf(size.toByte(), 0, 0, 0) + ByteArray(size + size % 2) { if (it < size) 7 else 0 }
    private fun webp(vararg chunks: ByteArray) = "RIFF1234WEBP".toByteArray() + chunks.fold(ByteArray(0), ByteArray::plus)

    private fun frame(x: Int, y: Int, wide: Int, tall: Int, ms: Int, picture: ByteArray, blends: Boolean = false) =
        WebpFrame(x, y, wide, tall, ms, blends, vanishes = false, picture)

    @Test
    fun framesPutTogetherAreReadAsTheyWere() {
        val still = webp(chunk("VP8X", 10), chunk("ICCP", 4), chunk("ALPH", 3), chunk("VP8 ", 5))
        val sent = listOf(frame(0, 0, 512, 512, 80, still), frame(10, 300, 301, 7, 1160, still, blends = true))
        val webp = AnimatedWebp.read(AnimatedWebp.write(512, 512, sent))!!
        assertEquals(listOf(512, 512, 1240), listOf(webp.width, webp.height, webp.durationMs))
        fun WebpFrame.how() = listOf(x, y, width, height, durationMs, blends, vanishes)
        assertEquals(sent.map { it.how() }, webp.frames.map { it.how() })
        val pixels = chunk("ALPH", 3) + chunk("VP8 ", 5)
        for (frame in webp.frames) assertArrayEquals("nothing else goes in a frame", pixels, frame.picture.copyOfRange(30, frame.picture.size))
    }

    @Test
    fun theFileSaysHowLongItIs() {
        val bytes = AnimatedWebp.write(512, 512, listOf(frame(0, 0, 512, 512, 80, webp(chunk("VP8L", 9)))))
        assertEquals(bytes.size - 8, (0..3).sumOf { (bytes[4 + it].toInt() and 0xFF) shl 8 * it })
    }

    @Test
    fun onlyWhatWhatsAppTakesGoesAsItIs() {
        val still = webp(chunk("VP8L", 9))
        fun taken(side: Int, vararg lengths: Int) = WhatsAppFiles.isTaken(AnimatedWebp.write(side, side, lengths.map { frame(0, 0, side, side, it, still) }))
        assertTrue(taken(512, 100, 9_900))
        assertFalse("too long", taken(512, 100, 9_901))
        assertFalse("too fast", taken(512, 7, 100))
        assertFalse("does not move", taken(512, 100))
        assertFalse("too small", taken(400, 100, 100))
        assertFalse(WhatsAppFiles.isTaken(still))
    }

    @Test
    fun aSoundHasNoListOfEditsAndNothingElseMoves() {
        fun mp4(edits: String) = box("ftyp", ByteArray(4)) +
            box("moov", box("mvhd", ByteArray(9)) + box("trak", box("tkhd", ByteArray(3)) + box(edits, box("elst", ByteArray(16))))) +
            box("mdat", "edts, as a sound may well have".toByteArray())
        assertArrayEquals(mp4("free"), WhatsAppFiles.withoutEdits(mp4("edts")))
        val cut = mp4("edts").copyOf(40)
        assertArrayEquals("cut short", cut, WhatsAppFiles.withoutEdits(cut))
    }

    private val pack = WhatsAppPack("kibo5", "Cats \"&\" dogs", 3, moves = true, folder = 2, items = listOf(
        WhatsAppPack.Item("12.moving.webp", "\uD83D\uDC31", 77, hasSound = true), WhatsAppPack.Item("13.gif", "\uD83D\uDC31", 0, hasSound = false)
    ))

    private fun keep(pack: WhatsAppPack) = File(folder.root, "whatsapp_packs/${pack.id}").apply { mkdirs() }.also { place ->
        File(place, "pack.json").writeText(pack.write())
        for (name in listOf("tray.png", "12.webp", "12.m4a", "13.webp", "13.m4a")) File(place, name).writeText(name)
    }

    @Test
    fun aPackIsReadAsItWasWritten() {
        assertEquals(pack, WhatsAppPack.read("kibo5", pack.write()))
        assertNull(WhatsAppPack.read("kibo5", "{}"))
        assertEquals(listOf("12.webp" to "12.m4a", "13.webp" to "13.m4a"), pack.items.map { it.picture to it.sound })
    }

    @Test
    fun othersReadOnlyWhatIsInAPack() {
        val context = FakeContext(folder.root)
        keep(pack)
        File(folder.root, "secret").writeText("no")
        assertEquals("12.m4a", WhatsAppPacks.file(context, "kibo5", "12.m4a")?.readText())
        assertEquals("tray.png", WhatsAppPacks.file(context, "kibo5", "tray.png")?.readText())
        for ((id, name) in listOf("kibo5" to "13.m4a", "kibo5" to "pack.json", "kibo5" to "../../secret", ".." to "secret", "../whatsapp_packs/kibo5" to "tray.png")) {
            assertNull("$id $name", WhatsAppPacks.file(context, id, name))
        }
    }

    @Test
    fun oneHalfMadeOrBrokenIsNotThere() {
        val context = FakeContext(folder.root)
        keep(pack.copy(id = "kibo5.new"))
        File(folder.root, "whatsapp_packs/kibo6").mkdirs()
        assertEquals(emptyList<WhatsAppPack>(), WhatsAppPacks.all(context))
    }

    @Test
    fun aFolderFindsItsPackByWhatIsInIt() {
        val context = FakeContext(folder.root)
        keep(pack)
        assertEquals(pack, WhatsAppPacks.of(context, 2, listOf("13.gif", "14.gif")))
        assertNull("another folder with the same number", WhatsAppPacks.of(context, 2, listOf("14.gif")))
        assertNull(WhatsAppPacks.of(context, 3, listOf("13.gif")))
    }
}
