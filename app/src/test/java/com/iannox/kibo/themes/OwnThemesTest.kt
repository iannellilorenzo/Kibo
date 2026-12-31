package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.keyboard.KeyLights
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.PerApp
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.themes.ThemeSlot.ALWAYS
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.contrast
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
        assertNull(OwnThemes.active(context, ALWAYS))
        OwnThemes.add(context, ALWAYS, "Night", look)
        assertEquals(OwnTheme(1, "Night", navy, cream, ink, red), OwnThemes.active(context, ALWAYS))
        assertTrue(ThemePick.current(context).setsAccent)
    }

    @Test
    fun changesTouchOneThemeOnly() {
        OwnThemes.add(context, ALWAYS, "One", look)
        OwnThemes.add(context, ALWAYS, "Two", look)
        OwnThemes.change(context, 2) { copy(name = "Tw\u001Fo", keys = navy) }
        OwnThemes.VEIL.of(2).set(context, 200)
        assertEquals(90, OwnThemes.VEIL.of(2).get(context))
        assertEquals(listOf("One", "Two"), OwnThemes.all(context).map { it.name })
        assertEquals(listOf(cream, navy), OwnThemes.all(context).map { it.keys })
        assertEquals(OwnThemes.VEIL.default, OwnThemes.VEIL.of(1).get(context))
    }

    @Test
    fun deletingTheThemeThatIsOnGoesBackToTheDefaultOne() {
        OwnThemes.add(context, ALWAYS, "One", look)
        OwnThemes.add(context, ALWAYS, "Two", look)
        OwnThemes.delete(context, 2)
        assertEquals(ThemeSettings.THEME_DYNAMIC, ThemeSettings.THEME_MODE.get(context))
        assertEquals(listOf("One"), OwnThemes.all(context).map { it.name })
    }

    @Test
    fun aDeletedThemeIsLeftBehindWhereverItIsOn() {
        OwnThemes.add(context, ThemeSlot.LIGHT, "Day", look)
        OwnThemes.add(context, ThemeSlot.DARK, "Night", look)
        OwnThemes.select(context, ALWAYS, OwnThemes.all(context)[1])
        OwnThemes.delete(context, 2)
        assertEquals("Day", OwnThemes.active(context, ThemeSlot.LIGHT)?.name)
        assertEquals(ThemeSettings.THEME_DARK, ThemeSlot.DARK.mode.get(context))
        assertEquals(ThemeSettings.THEME_DYNAMIC, ALWAYS.mode.get(context))
    }

    @Test
    fun aDeletedThemeComesBackAsItWas() {
        for (name in listOf("One", "Two", "Three")) OwnThemes.add(context, ALWAYS, name, look)
        val before = OwnThemes.all(context)
        val two = ThemePick(ThemeSettings.THEME_OWN, 2)
        OwnThemes.select(context, ALWAYS, before[1])
        AppThemes.set(context, "app", two)
        KeyboardSettings.KEY_LIGHT_PER_THEME.set(context, true)
        KeyLights.change(context, two) { copy(style = KeyLights.WAVE) }
        val light = KeyLights.of(context, two)
        OwnThemes.delete(context, 2)
        assertEquals(emptyMap<String, ThemePick>(), AppThemes.all(context))
        OwnThemes.undoDelete(context)
        assertEquals(before, OwnThemes.all(context))
        assertEquals("Two", OwnThemes.active(context, ALWAYS)?.name)
        assertEquals(mapOf("app" to two), AppThemes.all(context))
        assertEquals(light, KeyLights.of(context, two))
        OwnThemes.undoDelete(context)
        assertEquals("only once", before, OwnThemes.all(context))
    }

    @Test
    fun aThemeThatComesBackTakesThePlaceOfNoOther() {
        for (name in listOf("One", "Two")) OwnThemes.add(context, ALWAYS, name, look)
        OwnThemes.delete(context, 2)
        OwnThemes.add(context, ALWAYS, "New", look)
        OwnThemes.undoDelete(context)
        assertEquals(listOf("One" to 1, "Two" to 3, "New" to 2), OwnThemes.all(context).map { it.name to it.id })
        assertEquals("picked since", "New", OwnThemes.active(context, ALWAYS)?.name)
    }

    @Test
    fun themesKeepTheOrderTheyArePutIn() {
        for (name in listOf("One", "Two", "Three")) OwnThemes.add(context, ALWAYS, name, look)
        OwnThemes.sort(context, listOf(3, 1, 2))
        assertEquals(listOf("Three", "One", "Two"), OwnThemes.all(context).map { it.name })
        assertEquals("Three", OwnThemes.active(context, ALWAYS)?.name)
    }

    @Test
    fun theKeyboardChangesTheThemeOfTheAppItIsInWhereItHasOne() {
        val dark = ThemePick(ThemeSettings.THEME_DARK)
        PerApp.onEntered(context, "app")
        ThemePick.wear(context, dark)
        assertEquals(ThemeSettings.THEME_DARK, ALWAYS.mode.get(context))
        AppThemes.set(context, "app", dark)
        ThemePick.wear(context, ThemePick(ThemeSettings.THEME_AMOLED))
        assertEquals(ThemeSettings.THEME_DARK, ALWAYS.mode.get(context))
        assertEquals(ThemeSettings.THEME_AMOLED, ThemePick.current(context).mode)
        PerApp.onKeyboardStarted()
    }

    @Test
    fun aStylePickedFromTheKeyboardIsThatOfTheThemeIfItHasOne() {
        OwnThemes.add(context, ALWAYS, "One", look)
        BoxLook.wear(context, UiStyle.OUTLINE)
        assertEquals(UiStyle.OUTLINE, BoxLook.ofAllKeys(context).style)
        OwnThemes.change(context, 1) { copy(look = BoxLook(UiStyle.GLASS, clearPct = 70)) }
        BoxLook.wear(context, UiStyle.RAISED)
        assertEquals(BoxLook(UiStyle.RAISED, clearPct = 70), OwnThemes.find(context, 1)?.look)
        assertEquals(UiStyle.OUTLINE, BoxLook.ofAllKeys(context).style)
    }

    @Test
    fun theFirstOfTwoThemesIsTheOneAlreadyOn() {
        OwnThemes.add(context, ALWAYS, "One", look)
        ThemeSlot.startPair(context, now = ThemeSlot.DARK)
        assertEquals("One", OwnThemes.active(context, ThemeSlot.DARK)?.name)
        assertEquals(ThemeSettings.THEME_LIGHT, ThemeSlot.LIGHT.mode.get(context))
        ThemeSlot.DARK.mode.set(context, ThemeSettings.THEME_AMOLED)
        ThemeSlot.startPair(context, now = ThemeSlot.LIGHT)
        assertEquals("picked once, kept", ThemeSettings.THEME_LIGHT, ThemeSlot.LIGHT.mode.get(context))
        assertEquals("One", OwnThemes.active(context, ALWAYS)?.name)
    }

    @Test
    fun onlyThePhotosOfThemesAreKept() {
        val photos = folder.newFolder("theme_photos")
        for (photo in listOf(5, 6, 7)) photos.resolve("$photo.jpg").writeText("")
        OwnThemes.add(context, ALWAYS, "One", look)
        OwnThemes.change(context, 1) { copy(photo = 5) }
        assertEquals(listOf("5.jpg"), photos.list()?.toList())
        OwnThemes.delete(context, 1)
        assertEquals("the theme may still come back", listOf("5.jpg"), photos.list()?.toList())
        OwnThemes.forgetDeleted(context)
        assertEquals(0, photos.list()?.size)
    }

    @Test
    fun brokenEntriesAreLeftOut() {
        OwnThemes.add(context, ALWAYS, "One", look)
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
        assertEquals(SavedPhoto(7), theme.palette(hasPhoto = true).photo?.picture)
    }

    @Test
    fun themesMadeBeforeFontsHaveTheUsualOne() {
        KiboPrefs.prefs(context).edit().putString(OwnThemes.KEY, listOf(1, "Old", navy, cream, ink, red, 0, 80, 40, 50).joinToString(SEP)).apply()
        assertEquals(KeyFonts.USUAL, OwnThemes.find(context, 1)!!.font)
        OwnThemes.change(context, 1) { copy(font = 2) }
        assertEquals(2, OwnThemes.find(context, 1)!!.font)
    }

    @Test
    fun aThemeCanHaveASoundOfItsOwn() {
        val own = ThemePick(ThemeSettings.THEME_OWN, 1)
        KiboPrefs.prefs(context).edit().putString(OwnThemes.KEY, listOf(1, "Old", navy, cream, ink, red, 0, 80, 40, 50, 2).joinToString(SEP)).apply()
        FeedbackSettings.KEY_SOUND_KIND.set(context, 3)
        assertEquals("made before sounds", 3, KeySounds.of(context, own))
        OwnThemes.change(context, 1) { copy(sound = 4) }
        assertEquals(4, KeySounds.of(context, own))
        assertEquals(3, KeySounds.of(context, ThemePick(ThemeSettings.THEME_DARK, 0)))
    }

    @Test
    fun aThemeCanHaveKeysOfItsOwn() {
        val own = ThemePick(ThemeSettings.THEME_OWN, 1)
        KiboPrefs.prefs(context).edit().putString(OwnThemes.KEY, listOf(1, "Old", navy, cream, ink, red, 0, 80, 40, 50, 2, 3).joinToString(SEP)).apply()
        KeyboardSettings.KEY_STYLE.set(context, UiStyle.OUTLINE.ordinal)
        assertEquals("made before styles", UiStyle.OUTLINE, BoxLook.ofKeys(context, own).style)
        OwnThemes.CLEAR.of(1).set(context, 70)
        assertNull("there is nothing to change yet", OwnThemes.find(context, 1)!!.look)
        OwnThemes.change(context, 1) { copy(look = BoxLook(UiStyle.GLASS)) }
        OwnThemes.CLEAR.of(1).set(context, 70)
        assertEquals(BoxLook(UiStyle.GLASS, clearPct = 70), BoxLook.ofKeys(context, own))
        assertEquals(UiStyle.OUTLINE, BoxLook.ofKeys(context, ThemePick(ThemeSettings.THEME_DARK, 0)).style)
    }

    @Test
    fun aThemeCanHaveAShapeOfItsOwn() {
        val own = ThemePick(ThemeSettings.THEME_OWN, 1)
        OwnThemes.add(context, ALWAYS, "One", look)
        KeyboardSettings.KEY_CORNER_RADIUS_DP.set(context, 20)
        assertEquals(KeyShape.ofAll(context), KeyShape.of(context, own))
        for (style in listOf(null, BoxLook(UiStyle.GLASS))) {
            OwnThemes.change(context, 1) { copy(look = style, shape = KeyShape(2, 0, true)) }
            OwnThemes.RADIUS.of(1).set(context, 4)
            assertEquals(KeyShape(4, 0, true), KeyShape.of(context, own))
            assertEquals("the shape takes no style with it", style, OwnThemes.find(context, 1)!!.look)
        }
        assertEquals(20, KeyShape.of(context, ThemePick(ThemeSettings.THEME_DARK, 0)).radiusDp)
    }

    @Test
    fun aThemeCanHaveABackgroundAndASecondColorOfItsOwn() {
        OwnThemes.add(context, ALWAYS, "One", look)
        for (shape in listOf(null, KeyShape(2, 0, true))) {
            for (own in listOf(BoxLook(UiStyle.GLASS, backdropPct = 0, second = red), BoxLook(UiStyle.GLASS, frostPct = 80, bendPct = 0))) {
                OwnThemes.change(context, 1) { copy(look = own, shape = shape) }
                assertEquals(own to shape, OwnThemes.find(context, 1)!!.run { this.look to this.shape })
            }
        }
        OwnThemes.BACKDROP.of(1).set(context, 500)
        OwnThemes.SECOND.of(1).set(context, BoxLook.AS_ACCENT)
        OwnThemes.FROST.of(1).set(context, BoxLook.FROST_PCT)
        OwnThemes.BEND.of(1).set(context, BoxLook.BEND_PCT)
        assertEquals(BoxLook(UiStyle.GLASS), OwnThemes.find(context, 1)!!.look)
    }

    @Test
    fun twoCopiesOfAThemeHaveTwoNames() {
        val sea = OwnTheme(id = 0, "Sea", navy, cream, ink, red, look = BoxLook(UiStyle.GLASS))
        repeat(2) { OwnThemes.addCopy(context, ALWAYS, sea) }
        val (first, second) = OwnThemes.all(context)
        assertEquals("${first.name} (2)", second.name)
        assertEquals(second, OwnThemes.active(context, ALWAYS))
        assertEquals(first, second.copy(id = first.id, name = first.name))
    }

    @Test
    fun aCopyIsAllAsTheThemeItComesFrom() {
        KeyboardSettings.KEY_LIGHT_PER_THEME.set(context, true)
        OwnThemes.add(context, ALWAYS, "Sea", look)
        OwnThemes.change(context, 1) { copy(photo = 7, shape = KeyShape(2, 0, true)) }
        val sea = OwnThemes.find(context, 1)!!
        KeyLights.change(context, ThemePick(ThemeSettings.THEME_OWN, 1)) { copy(style = KeyLights.WAVE) }
        repeat(2) { OwnThemes.duplicate(context, ALWAYS, OwnThemes.active(context, ALWAYS)!!) }
        assertEquals(listOf("Sea", "Sea (2)", "Sea (3)"), OwnThemes.all(context).map { it.name })
        assertEquals(sea.copy(id = 3, name = "Sea (3)"), OwnThemes.active(context, ALWAYS))
        assertEquals(KeyLights.WAVE, KeyLights.of(context, ThemePick(ThemeSettings.THEME_OWN, 3)).style)
        OwnThemes.change(context, 3) { copy(accent = navy) }
        assertEquals(sea, OwnThemes.find(context, 1))
    }

    @Test
    fun theScreensFollowTheKeysUnlessToldOtherwise() {
        KeyboardSettings.KEY_STYLE.set(context, UiStyle.GLASS.ordinal)
        KeyboardSettings.KEY_CLEAR_PCT.set(context, BoxLook.CLEAR_RANGE.last)
        assertEquals("no clearer than text can be read on", BoxLook(UiStyle.GLASS, BoxLook.MOST_CLEAR_SCREEN), BoxLook.ofScreens(context))
        ScreenSettings.SCREEN_STYLE.set(context, UiStyle.MATERIAL.ordinal)
        assertEquals(UiStyle.MATERIAL, BoxLook.ofScreens(context).style)
    }

    @Test
    fun aStyleThisKiboLacksIsThatOfTheOtherThemes() {
        fun saved(vararg look: Any) = KiboPrefs.prefs(context).edit()
            .putString(OwnThemes.KEY, (listOf(1, "New", navy, cream, ink, red, 0, 80, 40, 50, 2, 3) + look).joinToString(SEP)).apply()
        saved(99, 50, 3)
        assertNull(OwnThemes.find(context, 1)!!.look)
        saved(UiStyle.BLOCKS.ordinal, 500, 0)
        assertEquals(BoxLook(UiStyle.BLOCKS, BoxLook.CLEAR_RANGE.last, BoxLook.DEPTH_RANGE.first), OwnThemes.find(context, 1)!!.look)
    }
}
