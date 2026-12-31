package com.iannox.kibo.themes

import com.iannox.kibo.FakeContext
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.themes.ThemeSlot.ALWAYS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhotoTurnsTest {
    @get:Rule
    val folder = TemporaryFolder()
    private lateinit var context: FakeContext

    private fun colors(n: Int) = ThemeColors(0xFF000000.toInt() + n, 0xFF000100.toInt() + n, 0xFFFFFF00.toInt() + n, 0xFF00FF00.toInt() + n)
    private val plain = OwnTheme(1, "Trips", 0, 0, 0, 0).withColors(colors(1))
    private val three = plain.withPhoto(11, null).withPhoto(12, colors(2)).withPhoto(13, colors(3))
    private fun day(n: Int) = n * PhotoTurns.DAY_MS + 5

    @Before
    fun setUp() {
        context = FakeContext(folder.root)
    }

    @Test
    fun eachDayHasItsPhotoAndItsColorsAndThenTheyStartOver() {
        val shown = (0..3).map { three.at(day(it)) }
        assertEquals(listOf(11L, 12L, 13L, 11L), shown.map { it.photo })
        assertEquals(listOf(1, 2, 3, 1).map(::colors), shown.map { it.colors })
        assertEquals(three.copyTurns { copy(since = 3) }, shown[3])
    }

    @Test
    fun aKeyboardUnusedForDaysIsWhereItWouldHaveBeen() {
        val used = (1..5).fold(three) { theme, day -> theme.at(day(day)) }
        assertEquals(three.at(day(5)), used)
        assertEquals("the clock was set back", 11L, used.at(day(0)).photo)
    }

    @Test
    fun aPhotoAloneStaysForGood() {
        val one = plain.withPhoto(11, null)
        assertEquals(one, one.at(day(9)))
        assertEquals(plain, plain.at(day(9)))
    }

    @Test
    fun byTheHourTheyChangeByTheHour() {
        val hourly = three.copyTurns { copy(isHourly = true) }
        assertEquals(12L, hourly.at(PhotoTurns.HOUR_MS).photo)
        assertEquals(PhotoTurns.HOUR_MS - 5, hourly.turns.msToTurn(5))
        assertEquals(PhotoTurns.DAY_MS - 5, three.turns.msToTurn(5))
    }

    @Test
    fun theOneShownNowIsFollowedByThoseAfterIt() {
        val now = three.showing(13)
        assertEquals(listOf(13L, 11L, 12L), now.photos)
        assertEquals(colors(3), now.colors)
    }

    @Test
    fun aPhotoTakenAwayLeavesItsPlaceToTheNext() {
        val without = three.withoutPhoto(11)
        assertEquals(listOf(12L, 13L), without.photos)
        assertEquals(colors(2), without.colors)
        assertEquals(listOf(11L, 13L), three.withoutPhoto(12).photos)
        assertEquals(emptyList<Long>(), three.withoutPhoto(12).withoutPhoto(13).withoutPhoto(11).photos)
    }

    @Test
    fun anEditIsOfThePhotoItWasMadeOnEvenIfAnotherHadItsTurn() {
        val later = three.at(day(1))
        val edited = later.changedWith(11) { copy(photo = 21).withColors(colors(9)) }
        assertEquals(12L, edited.photo)
        assertEquals(colors(2), edited.colors)
        assertEquals(listOf(WaitingPhoto(13, colors(3)), WaitingPhoto(21, colors(9))), edited.turns.waiting)
        assertEquals("one that is gone", later.copy(name = "x"), later.changedWith(99) { copy(name = "x") })
    }

    @Test
    fun aThemeTakesNoMoreThanItHasRoomFor() {
        val full = (1L..30L).fold(plain) { theme, photo -> theme.withPhoto(photo, null) }
        assertEquals((1L..PhotoTurns.MOST).toList(), full.photos)
    }

    @Test
    fun whatIsChangedIsOfThePhotoOnShowUnlessAllHaveTheSameColors() {
        OwnThemes.add(context, ALWAYS, three)
        OwnThemes.change(context, 1) { withColors(colors(7)) }
        val own = OwnThemes.find(context, 1)!!
        assertEquals(1, own.turns.waiting.count { it.colors == colors(2) })
        assertEquals(colors(7), own.colors)
        OwnThemes.change(context, 1) { copyTurns { copy(hasOwnColors = false) } }
        assertEquals(listOf(colors(7), colors(7)), OwnThemes.find(context, 1)!!.turns.waiting.map { it.colors })
    }

    @Test
    fun inAnotherOrderTheFirstIsOnShowAndNoneIsLost() {
        val arranged = three.arranged(listOf(13, 11, 12))
        assertEquals(listOf(13L, 11L, 12L), arranged.photos)
        assertEquals(colors(3), arranged.colors)
        assertEquals("one the user did not see yet goes last", listOf(13L, 11L, 12L), three.arranged(listOf(13, 11)).photos)
        assertEquals(plain, plain.arranged(listOf(11)))
    }

    private val corner = PhotoPlace(0f, 1f, 2.5f)

    @Test
    fun eachPhotoTakesItsPlaceAlong() {
        val placed = three.withPlace(11, corner).withPlace(13, PhotoPlace(0.25f))
        assertEquals(listOf(corner, PhotoPlace(), PhotoPlace(0.25f)), listOf<Long>(11, 12, 13).map(placed::placeOf))
        assertEquals(PhotoPlace(), placed.at(day(1)).place)
        assertEquals(PhotoPlace(0.25f), placed.at(day(2)).place)
        assertEquals("back again", corner, placed.at(day(3)).place)
        assertEquals("one that is gone", placed, placed.withPlace(99, corner))
    }

    @Test
    fun placesAreKeptAndThoseOfAnOlderKiboAreOfAllThePhotos() {
        val theme = OwnThemes.add(context, ALWAYS, three.withPlace(11, corner).withPlace(12, PhotoPlace(0.1f, 1 / 3f, 1.7f)).copyTurns { copy(since = turn()) })
        assertEquals(theme, OwnThemes.find(context, 1))
        val old = OwnThemes.stored(context)!!.split(SEP).filterNot { it.startsWith("place") }.toMutableList()
        old[9] = "20"
        KiboPrefs.prefs(context).edit().putString(OwnThemes.KEY, old.joinToString(SEP)).apply()
        assertEquals(List(3) { PhotoPlace.at(20) }, OwnThemes.find(context, 1)!!.run { photos.map(::placeOf) })
    }

    @Test
    fun itIsKeptAsItIs() {
        val theme = OwnThemes.add(context, ALWAYS, three.copy(name = "a=b", scene = Scene.WAVES.number).copyTurns { copy(isHourly = true, since = turn()) })
        val stored = OwnThemes.stored(context)
        assertEquals(theme, OwnThemes.find(context, 1))
        assertEquals(setOf(11L, 12L, 13L), OwnThemes.photosIn(stored))
        assertEquals(theme.scenePick, ScenePick.of(context, ThemePick(ThemeSettings.THEME_OWN, 1)))
    }

    @Test
    fun colorsAreAsDarkAsTheTheme() {
        val dark = colors(1)
        val light = ThemeColors(-1, -1, 0, 0)
        assertEquals(dark, plain.pickFrom(listOf(listOf(dark, colors(2)), listOf(light))))
        assertEquals(light, plain.withColors(light).pickFrom(listOf(listOf(dark), listOf(light))))
        assertNull(plain.pickFrom(emptyList()))
    }

    @Test
    fun aFileBringsAllThePhotos() {
        val waiting = listOf(ThemeFile.Waiting(byteArrayOf(5), byteArrayOf(6), colors(2), corner), ThemeFile.Waiting(byteArrayOf(7), null, colors(3)))
        val sent = three.copy(scene = Scene.NONE).copyTurns { copy(isHourly = true, hasOwnColors = false) }
        val content = ThemeFile.read(ThemeFile.write(sent, byteArrayOf(1), waiting = waiting))!!
        assertEquals(sent.copy(id = 0, photo = 0).copyTurns { copy(waiting = emptyList()) }, content.theme)
        assertEquals(waiting.map { it.colors to it.place }, content.waiting.map { it.colors to it.place })
        assertEquals(listOf(6.toByte(), null), content.waiting.map { it.motion?.single() })
        assertTrue(ThemeFile.read(ThemeFile.write(plain, null))!!.waiting.isEmpty())
    }
}
