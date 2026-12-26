package com.iannox.kibo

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
        accent = 0xFFD02030.toInt(), photo = 12, keyOpacity = 40, veil = 55, photoPosition = 10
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
}
