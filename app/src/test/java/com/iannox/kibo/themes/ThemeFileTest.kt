package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.fonts.FontFace
import com.iannox.kibo.fonts.FontFiles
import com.iannox.kibo.fonts.FontReader
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.UiStyle
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThemeFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val theme = OwnTheme(
        id = 4, name = "Mare è", background = 0xFF001840.toInt(), keys = 0xFFFFF4E0.toInt(), text = 0xFF202020.toInt(),
        accent = 0xFFD02030.toInt(), photo = 12, keyOpacity = 40, veil = 55, place = PhotoPlace(0.1f, 0.35f, 2.5f)
    )

    private fun edited(from: String, to: String): ThemeFile.Content? {
        val file = ThemeFile.write(theme, null)
        check(from in file)
        return ThemeFile.read(file.replace(from, to))
    }

    @Test
    fun aThemeComesBackAsItWasButForTheNumbersOfThisPhone() {
        val content = ThemeFile.read(ThemeFile.write(theme, byteArrayOf(1, -2, 3)))!!
        assertEquals(theme.copy(id = 0, photo = 0), content.theme)
        assertArrayEquals(byteArrayOf(1, -2, 3), content.photo)
        assertNull(ThemeFile.read(ThemeFile.write(theme, null))!!.photo)
        assertArrayEquals(byteArrayOf(4, 5), ThemeFile.read(ThemeFile.write(theme, byteArrayOf(1), motion = byteArrayOf(4, 5)))!!.motion)
        assertNull(content.motion)
    }

    @Test
    fun whatIsNotAThemeIsTurnedDown() {
        for (text in listOf("", "hello", "[]", "{}", """{"format":"kibo-settings","values":{}}""")) assertNull(text, ThemeFile.read(text))
        assertNull(edited("#001840", "blue"))
        assertNull(edited("#001840", "#-01840"))
        assertNull(edited("\"accent\"", "\"other\""))
    }

    @Test
    fun valuesOutOfRangeAreBroughtBackIn() {
        assertEquals(OwnThemes.VEIL.of(1).max, edited("\"veil\": 55", "\"veil\": 5000")!!.theme.veil)
        assertEquals(OwnThemes.VEIL.default, edited("\"veil\": 55", "\"veil\": \"x\"")!!.theme.veil)
        assertEquals("Mare", edited("Mare è", "Ma\\u001Fre\\u001E\\n\\u202E")!!.theme.name)
        assertEquals(40, edited("Mare è", "a".repeat(5000))!!.theme.name.length)
    }

    @Test
    fun aBrokenPhotoLeavesTheColors() {
        val file = ThemeFile.write(theme, byteArrayOf(1, 2, 3)).replace("AQID", "?!")
        val content = ThemeFile.read(file)
        assertNotNull(content)
        assertNull(content!!.photo)
    }

    private fun font(name: String) = FontReader.Family("Mine", FontFiles(listOf(FontFace.read(javaClass.getResourceAsStream("/fonts/$name")!!.readBytes()).single().toFile()), name == "variable.ttf"))

    @Test
    fun aFontOfTheUsersComesAlong() {
        for (name in listOf("500.ttf", "variable.ttf")) {
            val sent = font(name)
            val content = ThemeFile.read(ThemeFile.write(theme.copy(font = 1_800_000_000), null, sent))!!
            assertEquals("a number of this phone", KeyFonts.USUAL, content.theme.font)
            assertEquals("Mine", content.font!!.name)
            assertEquals(sent.files.isVariable, content.font!!.files.isVariable)
            assertArrayEquals(sent.files.files.single(), content.font!!.files.files.single())
        }
    }

    @Test
    fun aFontOfAndroidIsNamedByItsNumber() {
        val content = ThemeFile.read(ThemeFile.write(theme.copy(font = 2), null))!!
        assertEquals(2, content.theme.font)
        assertNull(content.font)
    }

    @Test
    fun aSoundThisKiboLacksIsTheUsualOne() {
        assertEquals(3, ThemeFile.read(ThemeFile.write(theme.copy(sound = 3), null))!!.theme.sound)
        assertEquals(KeySounds.USUAL, ThemeFile.read(ThemeFile.write(theme.copy(sound = 99), null))!!.theme.sound)
    }

    @Test
    fun aBrokenFontLeavesTheTheme() {
        val file = ThemeFile.write(theme, null, font("500.ttf"))
        val content = ThemeFile.read(file.replace(Regex("\"files\": \\[[^]]*]"), "\"files\": [\"AQID\"]"))
        assertNotNull(content)
        assertNull(content!!.font)
    }

    @Test
    fun sharedFilesStayADayForAppsThatSendLater() {
        val context = FakeContext(folder.root)
        ThemeFile.prepare(context, theme.copy(name = "Old")).setLastModified(System.currentTimeMillis() - 25 * 60 * 60 * 1000L)
        val first = ThemeFile.prepare(context, theme)
        val second = ThemeFile.prepare(context, theme.copy(name = "../a/b" + "c".repeat(500)))
        assertEquals(ThemeFile.folder(context), second.parentFile)
        assertEquals(setOf(first.name, second.name), ThemeFile.folder(context).list()?.toSet())
        assertEquals("Kibo.kibo-theme.json", ThemeFile.prepare(context, theme.copy(name = " ")).name)
    }

    @Test
    fun anAddedThemeGetsANumberOfItsOwn() {
        val context = FakeContext(folder.root)
        repeat(2) { OwnThemes.add(context, ThemeSlot.ALWAYS, theme.copy(id = 0, photo = 0)) }
        assertEquals(listOf(1, 2), OwnThemes.all(context).map { it.id })
        assertEquals(2, OwnThemes.active(context, ThemeSlot.ALWAYS)?.id)
    }

    @Test
    fun theStyleOfTheKeysComesAlong() {
        val look = BoxLook(UiStyle.RAISED, depthDp = 5, backdropPct = 30, second = 0xFF112233.toInt(), frostPct = 70, bendPct = 150)
        val file = ThemeFile.write(theme.copy(look = look), null)
        assertEquals(look, ThemeFile.read(file)!!.theme.look)
        assertNull("one this Kibo lacks", ThemeFile.read(file.replace("raised", "velvet"))!!.theme.look)
        assertNull(ThemeFile.read(ThemeFile.write(theme, null))!!.theme.look)
    }

    @Test
    fun theShapeOfTheKeysComesAlong() {
        val shape = KeyShape(radiusDp = 3, gapDp = 1, hasBorders = true)
        val file = ThemeFile.write(theme.copy(shape = shape), null)
        assertEquals(shape, ThemeFile.read(file)!!.theme.shape)
        assertNull(ThemeFile.read(ThemeFile.write(theme, null))!!.theme.shape)
    }
}
