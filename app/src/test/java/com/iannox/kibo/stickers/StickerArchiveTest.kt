package com.iannox.kibo.stickers

import com.iannox.kibo.FakeContext
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerDrawing
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerPhoto
import com.iannox.kibo.stickers.design.Stroke
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.attribute.FileTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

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
        val contents = StickerArchive.peek(phone("new"), packed().inputStream(), shown = 1)!!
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
        assertEquals(null, StickerArchive.peek(phone("new"), zip("a.webp" to "cat").inputStream(), shown = 1))
        assertEquals(null, StickerArchive.peek(phone("other"), "not a zip".byteInputStream(), shown = 1))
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

    private fun template(borderPct: Int, vararg layers: StickerLayer) =
        StickerProject(StickerDesign(borderPct = borderPct, layers = layers.toList()), clip = null, caption = "")

    private val drawn get() = StickerLayer(StickerDrawing(listOf(Stroke(7, 10f).apply { add(1f, 2f) })))
    private val photo get() = StickerLayer(StickerPhoto(LayerPicture(byteArrayOf(1, 2, 3)), StickerPhoto.Kind.PHOTO))

    private fun FakeContext.borders() = StickerTemplates.all(this).map { StickerTemplates.kept(this, it)!!.design.borderPct }

    private fun FakeContext.exportTemplates(withPhotos: Boolean = true) = ByteArrayOutputStream().also {
        StickerArchive.write(this, it, templates = StickerTemplates.all(this).asReversed(), withPhotos = withPhotos)
    }.toByteArray()

    private fun StickerTemplates.Kept.counts() = listOf(added, alreadyHere, leftOut)

    @Test
    fun templatesGoWithTheStickersAndKeepTheirOrder() {
        val zip = phone("old").run {
            sticker("1.webp", "cat", 100 * day)
            StickerTemplates.add(this, template(1, photo))
            StickerTemplates.add(this, template(2, drawn))
            assertEquals("made at once, the last one still comes first", listOf(2, 1), borders())
            exportTemplates()
        }
        with(phone("new")) {
            StickerTemplates.add(this, template(2, drawn))
            val result = import(zip)
            assertEquals("their pictures are no stickers", listOf("cat"), contents())
            assertEquals(listOf(1, 1, 0), result.templates.counts())
            assertEquals(setOf(1, 2), borders().toSet())
            assertEquals("a second time adds nothing", listOf(0, 2, 0), import(zip).templates.counts())
            assertEquals("nothing is left behind", emptyList<String>(), cacheDir.list().orEmpty().toList())
        }
    }

    @Test
    fun theirPhotosMayStayHere() {
        val zip = phone("old").run {
            StickerTemplates.add(this, template(1, photo, drawn))
            // Nothing is left of it.
            StickerTemplates.add(this, template(0, photo))
            exportTemplates(withPhotos = false)
        }
        assertTrue("layer0" !in zip.toString(Charsets.ISO_8859_1))
        with(phone("new")) {
            import(zip)
            val layers = StickerTemplates.kept(this, StickerTemplates.all(this).single())!!.design.layers
            assertTrue(layers.single().content is StickerDrawing)
        }
    }

    @Test
    fun thereIsRoomForSomeTemplatesOnly() {
        val zip = phone("old").run {
            for (i in 1..3) StickerTemplates.add(this, template(i))
            exportTemplates()
        }
        with(phone("new")) {
            repeat(StickerTemplates.MAX - 1) { StickerTemplates.add(this, template(9)) }
            assertEquals(listOf(1, 0, 2), import(zip).templates.counts())
            assertEquals(StickerTemplates.MAX, StickerTemplates.all(this).size)
        }
    }

    @Test
    fun aFileWithATemplateOnlyIsAPackToo() = with(phone("new")) {
        val file = StickerArchive.prepare(this, "template", template(4, drawn))!!.readBytes()
        val contents = StickerArchive.peek(this, file.inputStream(), shown = 1)!!
        assertEquals(listOf(0, 1), listOf(contents.stickers, contents.templates))
        assertEquals(4, contents.designs.single().borderPct)
        assertEquals(listOf(1, 0, 0), import(file).templates.counts())
    }

    @Test
    fun brokenTemplatesAreLeftOut() {
        val good = phone("old").run {
            StickerTemplates.add(this, template(3))
            File(filesDir, "sticker_templates/${StickerTemplates.all(this).single()}/project.json").readText()
        }
        val index = "stickers.json" to """{"format":"kibo-stickers"}"""
        val zip = zip(
            index, "templates/0/project.json" to "{", "templates/1/project.json" to good.replace("\"borderPct\":3", "\"borderPct\":3000"),
            "templates/2/layer0" to "a picture alone", "templates/3/../../../stolen" to "not a picture", "templates/4/project.json" to good
        )
        with(phone("new")) {
            assertEquals(listOf(1, 0, 0), import(zip).templates.counts())
            assertEquals(listOf(3), borders())
            assertTrue(File(filesDir.parentFile, "stolen").exists().not())
        }
    }

    @Test
    fun aTemplateTakesNoPictureFromElsewhere() {
        val project = phone("old").run {
            StickerTemplates.add(this, template(1, photo))
            File(filesDir, "sticker_templates/${StickerTemplates.all(this).single()}/project.json").readText()
        }
        with(phone("new")) {
            sticker("1.webp", "private", 100 * day)
            val zip = zip("templates/0/project.json" to project.replace("\"layer0\"", "\"../../../stickers/1.webp\""))
            assertEquals(listOf(0, 0, 0), import(zip).templates.counts())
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
