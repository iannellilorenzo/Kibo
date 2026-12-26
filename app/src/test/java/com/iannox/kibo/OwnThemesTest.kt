package com.iannox.kibo

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OwnThemesTest {
    @get:Rule
    val folder = TemporaryFolder()
    private lateinit var context: FakeContext

    private val navy = 0xFF101840.toInt()
    private val cream = 0xFFFFF4E0.toInt()
    private val ink = 0xFF202020.toInt()
    private val red = 0xFFD02030.toInt()
    private val look = KeyboardPalette(navy, cream, 0, 0, 0, red, 0, ink, 0, 0, 0)

    @Before
    fun setUp() {
        context = FakeContext(folder.root)
    }

    @Test
    fun aNewThemeStartsFromTheOneThatIsOnAndTakesItsPlace() {
        assertNull(OwnThemes.active(context))
        OwnThemes.add(context, "Night", look)
        assertEquals(OwnTheme(1, "Night", navy, cream, ink, red), OwnThemes.active(context))
        assertTrue(KiboPrefs.themeSetsAccent(context))
    }

    @Test
    fun changesTouchOnlyTheThemeThatIsOn() {
        OwnThemes.add(context, "One", look)
        OwnThemes.add(context, "Two", look)
        OwnThemes.change(context) { copy(name = "Tw\u001Fo", keys = navy) }
        OwnThemes.VEIL.set(context, 200)
        assertEquals(90, OwnThemes.VEIL.get(context))
        assertEquals(listOf("One", "Two"), OwnThemes.all(context).map { it.name })
        assertEquals(listOf(cream, navy), OwnThemes.all(context).map { it.keys })
        OwnThemes.select(context, OwnThemes.all(context)[0])
        assertEquals(OwnThemes.VEIL.default, OwnThemes.VEIL.get(context))
    }

    @Test
    fun deletingTheThemeThatIsOnGoesBackToTheDefaultOne() {
        OwnThemes.add(context, "One", look)
        OwnThemes.add(context, "Two", look)
        OwnThemes.deleteActive(context)
        assertEquals(KiboPrefs.THEME_DYNAMIC, KiboPrefs.THEME_MODE.get(context))
        assertEquals(listOf("One"), OwnThemes.all(context).map { it.name })
        OwnThemes.deleteActive(context)
        assertEquals("with none on, nothing goes", 1, OwnThemes.all(context).size)
    }

    @Test
    fun onlyThePhotosOfThemesAreKept() {
        val photos = folder.newFolder("theme_photos")
        for (photo in listOf(5, 6, 7)) photos.resolve("$photo.jpg").writeText("")
        OwnThemes.add(context, "One", look)
        OwnThemes.change(context) { copy(photo = 5) }
        assertEquals(listOf("5.jpg"), photos.list()?.toList())
        OwnThemes.deleteActive(context)
        assertEquals(0, photos.list()?.size)
    }

    @Test
    fun brokenEntriesAreLeftOut() {
        OwnThemes.add(context, "One", look)
        val stored = FakePreferences.getString(OwnThemes.KEY, null)
        FakePreferences.edit().putString(OwnThemes.KEY, "junk\u001E$stored\u001E2\u001Fhalf").apply()
        assertEquals(listOf("One"), OwnThemes.all(context).map { it.name })
    }

    @Test
    fun whatIsWrittenOffTheKeysStaysReadable() {
        val theme = OwnTheme(1, "Night", navy, cream, ink, red)
        assertTrue(theme.isReadable)
        assertFalse(theme.copy(keys = ink).isReadable)
        for (background in listOf(navy, cream, red)) for (accent in listOf(navy, cream, red)) {
            val palette = theme.copy(background = background, accent = accent).palette(hasPhoto = false)
            assertTrue(contrast(palette.barText, background) >= 3f)
            assertTrue(contrast(palette.keyEnterText, accent) >= 3f)
            assertTrue(contrast(palette.keyText, palette.keyActionBg) >= 3f)
        }
        assertEquals("the letters' own color where it shows", ink, theme.copy(background = cream).palette(false).barText)
    }

    @Test
    fun onlyAPhotoIsSeenThrough() {
        val theme = OwnTheme(1, "Night", navy, cream, ink, red, photo = 7, keyOpacity = 50)
        assertEquals(cream, theme.palette(hasPhoto = false).keyBg)
        assertNull(theme.palette(hasPhoto = false).photo)
        assertEquals(127, theme.palette(hasPhoto = true).keyBg ushr 24)
        assertEquals(7L, theme.palette(hasPhoto = true).photo?.number)
    }
}
