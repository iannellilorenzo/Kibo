package com.iannox.kibo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.attribute.FileTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class StickerArchiveTest {
    @get:Rule
    val files = TemporaryFolder()

    /** Also leaves every stored setting behind. */
    private fun phone(name: String) = FakeContext(files.newFolder(name))

    private fun FakeContext.sticker(name: String, content: String, usedAt: Long) = File(Stickers.folder(this), name).run {
        writeText(content)
        setLastModified(usedAt)
    }

    private fun FakeContext.contents(folder: Int = StickerFolders.NONE) =
        Stickers.all(this, folder).map { File(Stickers.folder(this), it).readText() }

    private fun FakeContext.export() = ByteArrayOutputStream().also { StickerArchive.write(this, it) }.toByteArray()

    /** Takes as a picture whatever does not say otherwise. */
    private fun FakeContext.import(zip: ByteArray): StickerArchive.Result {
        var next = 0
        return StickerArchive.read(this, zip.inputStream()) { bytes ->
            if (bytes.decodeToString().startsWith("not a picture")) null
            else "new${next++}.webp".also { File(Stickers.folder(this), it).writeBytes(bytes) }
        }
    }

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
        }
    }.toByteArray()

    private val day = 24 * 60 * 60 * 1000L

    private fun exported(): ByteArray = phone("old").run {
        sticker("1.webp", "cat", 100 * day)
        sticker("2.gif", "dog", 101 * day)
        sticker("3.webp", "sun", 102 * day)
        File(Stickers.folder(this), "2.gif.png").writeText("a copy")
        StickerFolders.add(this, "😀")
        val pets = StickerFolders.add(this, "🐱")
        StickerFolders.move(this, listOf("1.webp", "2.gif"), pets.id)
        repeat(3) { StickerFolders.recordUse(this, "1.webp", 103 * day) }
        StickerWords.set(this, mapOf("1.webp" to listOf("meow", "good night"), "2.gif" to listOf("woof")))
        StickerCaptions.set(this, mapOf("3.webp" to "Good morning", "2.gif" to "Woof!"))
        export()
    }

    private fun packed(): ByteArray = phone("old").run {
        sticker("1.webp", "cat", 100 * day)
        sticker("2.webp", "dog", 101 * day)
        sticker("3.webp", "sun", 102 * day)
        StickerFolders.add(this, "😀")
        val pets = StickerFolders.add(this, "🐱")
        StickerFolders.move(this, listOf("1.webp", "2.webp"), pets.id)
        repeat(3) { StickerFolders.recordUse(this, "1.webp", 103 * day) }
        StickerWords.set(this, mapOf("1.webp" to listOf("meow"), "3.webp" to listOf("secret")))
        ByteArrayOutputStream().also { StickerArchive.write(this, it, pets) }.toByteArray()
    }

    @Test
    fun aPackHasOneFolderAndNothingOfTheOthers() {
        val pack = packed()
        val index = ZipInputStream(pack.inputStream()).run { nextEntry; readBytes().decodeToString() }
        for (kept in listOf("secret", "😀", "rank")) assertTrue(kept, kept !in index)
        with(phone("new")) {
            assertEquals(2, import(pack).added)
            assertEquals(listOf("cat", "dog"), contents())
            assertEquals(listOf("🐱"), StickerFolders.all(this).map { it.emoji })
            assertEquals(listOf("cat", "dog"), contents(StickerFolders.all(this).single().id))
            assertEquals("cat", File(Stickers.folder(this), Stickers.calledBy(this, "meow").single()).readText())
        }
    }

    @Test
    fun theWordsOfAPackMayBeLeftOut() {
        val pack = packed()
        with(phone("new")) {
            StickerArchive.read(this, pack.inputStream(), isPack = true, withWords = false) { bytes ->
                "${bytes.decodeToString()}.webp".also { File(Stickers.folder(this), it).writeBytes(bytes) }
            }
            assertEquals(emptyList<String>(), Stickers.calledBy(this, "meow"))
        }
    }

    @Test
    fun whatAPackHasIsToldBeforeItIsAdded() {
        val contents = StickerArchive.peek(packed().inputStream(), shown = 1)!!
        assertEquals("🐱", contents.emoji)
        assertEquals(2, contents.stickers)
        assertEquals(listOf("cat"), contents.pictures.map { it.decodeToString() })
        assertTrue(contents.hasWords)
        assertTrue(!contents.hasSounds)
    }

    @Test
    fun aPackMakesNoFolderWithoutAnEmojiOrStickers() {
        val index = """{"format":"kibo-stickers","folders":[{"id":1,"emoji":"a/b"},{"id":2,"emoji":"🐱"},{"id":3,"emoji":"🐶"}],
            "stickers":[{"file":"1.webp","folder":1},{"file":"2.webp","folder":2}]}"""
        val pack = zip("stickers.json" to index, "1.webp" to "cat", "2.webp" to "dog")
        with(phone("new")) {
            StickerArchive.read(this, pack.inputStream(), isPack = true) { bytes ->
                "${bytes.decodeToString()}.webp".also { File(Stickers.folder(this), it).writeBytes(bytes) }
            }
            assertEquals(listOf("🐱"), StickerFolders.all(this).map { it.emoji })
        }
    }

    @Test
    fun anyOtherZipIsNotAPack() {
        assertEquals(null, StickerArchive.peek(zip("a.webp" to "cat").inputStream(), shown = 1))
        assertEquals(null, StickerArchive.peek("not a zip".byteInputStream(), shown = 1))
    }

    @Test
    fun anotherPhoneGetsPicturesFoldersAndOrder() {
        val zip = exported()
        with(phone("new")) {
            val result = import(zip)
            assertEquals(listOf(3, 0), listOf(result.added, result.alreadyHere))
            assertEquals(listOf("cat", "sun", "dog"), contents())
            assertEquals(listOf("😀", "🐱"), StickerFolders.all(this).map { it.emoji })
            assertEquals(listOf("cat", "dog"), contents(StickerFolders.all(this)[1].id))
            assertEquals("cat", File(Stickers.folder(this), Stickers.calledBy(this, "good night").single()).readText())
            assertEquals("sun", File(Stickers.folder(this), StickerCaptions.all(this).entries.single { it.value == "Good morning" }.key).readText())
        }
    }

    @Test
    fun aSoundGoesWithItsSticker() {
        val zip = phone("old").run {
            sticker("1.webp", "cat", 100 * day)
            sticker("2.gif", "dog", 101 * day)
            File(Stickers.folder(this), "2.gif.mp4").writeText("1234ftyp woof")
            export()
        }
        with(phone("new")) {
            sticker("9.webp", "dog", 50 * day)
            assertEquals(listOf(1, 1), import(zip).run { listOf(added, alreadyHere) })
            assertEquals("the sound is not a sticker", setOf("cat", "dog"), contents().toSet())
            assertEquals("1234ftyp woof", File(Stickers.folder(this), "9.webp.mp4").readText())
            assertEquals(1, Stickers.folder(this).list { _, name -> name.endsWith(".mp4") }!!.size)
        }
    }

    @Test
    fun aSoundHereStaysAndWhatIsNoVideoIsLeftOut() = with(phone("new")) {
        sticker("9.webp", "dog", 50 * day)
        sticker("8.webp", "cat", 50 * day)
        File(Stickers.folder(this), "9.webp.mp4").writeText("mine")
        import(zip("a.webp" to "dog", "a.webp.mp4" to "1234ftyp other", "b.webp" to "cat", "b.webp.mp4" to "not a video"))
        assertEquals("mine", File(Stickers.folder(this), "9.webp.mp4").readText())
        assertEquals(false, File(Stickers.folder(this), "8.webp.mp4").exists())
    }

    @Test
    fun whatIsHereStaysAndIsNotDoubled() {
        val zip = exported()
        with(phone("new")) {
            sticker("9.webp", "dog", 50 * day)
            val pets = StickerFolders.add(this, "🐱")
            StickerFolders.add(this, "🌍")
            val result = import(zip)
            assertEquals(listOf(2, 1), listOf(result.added, result.alreadyHere))
            assertEquals("the one that was here had no folder", listOf("cat", "dog"), contents(pets.id))
            assertEquals(listOf("🐱", "🌍", "😀"), StickerFolders.all(this).map { it.emoji })
            assertEquals("a second time adds nothing", 0, import(zip).added)
            assertEquals(3, contents().size)
        }
    }

    @Test
    fun aFolderAndWordsPickedHereWin() {
        val zip = exported()
        with(phone("new")) {
            sticker("9.webp", "dog", 50 * day)
            val trips = StickerFolders.add(this, "🌍")
            StickerFolders.move(this, listOf("9.webp"), trips.id)
            StickerWords.set(this, mapOf("9.webp" to listOf("rex")))
            StickerCaptions.set(this, mapOf("9.webp" to "Rex!"))
            import(zip)
            assertEquals("Rex!", StickerCaptions.of(this, "9.webp"))
            assertEquals(listOf("dog"), contents(trips.id))
            assertEquals(listOf("rex"), StickerWords.of(this, "9.webp"))
        }
    }

    @Test
    fun anyZipOfPicturesWill() = with(phone("new")) {
        assertEquals(2, import(zip("holiday/" to "", "holiday/a.webp" to "a", "b.gif" to "b", "read me.txt" to "not a picture")).added)
        assertEquals(setOf("a", "b"), contents().toSet())
    }

    @Test
    fun brokenIndexesLoseOnlyTheFolders() {
        for ((i, index) in listOf(
            "{", "[]", """{"format":"other"}""", """{"format":"kibo-stickers","folders":3,"stickers":[7,{"file":"a.webp","folder":"x","rank":"y"}]}"""
        ).withIndex()) with(phone("new$i")) {
            assertEquals(index, 1, import(zip("stickers.json" to index, "a.webp" to "a")).added)
            assertEquals(listOf("a"), contents())
        }
    }

    @Test
    fun aFileCutShortGivesWhatItHas() {
        val zip = zip("a.webp" to "a", "b.webp" to "b".repeat(5000))
        assertEquals(1, phone("new").import(zip.copyOf(zip.size / 2)).added)
    }

    @Test
    fun aFileThatIsNoZipHasNone() = assertEquals(0, phone("new").import("not a zip".toByteArray()).added)

    @Test
    fun namesInAnotherAlphabetAreNoMatter() {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out, Charsets.ISO_8859_1).use { it.putNextEntry(ZipEntry("città.webp")) }
        }.toByteArray()
        assertEquals(1, phone("new").import(zip).added)
    }

    @Test
    fun picturesWithTheSameNameAllCount() {
        val twice = zip("a.webp" to "a", "b.webp" to "b").toString(Charsets.ISO_8859_1).replace("b.webp", "a.webp")
        assertEquals(2, phone("new").import(twice.toByteArray(Charsets.ISO_8859_1)).added)
    }

    @Test
    fun noneWasUsedBefore1970NorInTheFuture() = with(phone("new")) {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                for ((name, usedAt) in listOf("a.webp" to -365 * day, "b.webp" to System.currentTimeMillis() + 365 * day)) {
                    zip.putNextEntry(ZipEntry(name).setLastModifiedTime(FileTime.fromMillis(usedAt)))
                    zip.write(name.toByteArray())
                }
            }
        }.toByteArray()
        assertEquals(2, import(zip).added)
        assertTrue(Stickers.files(this).all { it.lastModified() <= System.currentTimeMillis() })
    }

    @Test
    fun readingStopsPastTheLimit() {
        assertArrayEquals(ByteArray(100), ByteArray(100).inputStream().readUpTo(100))
        assertEquals(null, ByteArray(101).inputStream().readUpTo(100))
    }
}
