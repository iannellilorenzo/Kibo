package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.keyboard.GlideTrails
import com.iannox.kibo.keyboard.KeyEffects
import com.iannox.kibo.keyboard.KeyLights
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.IntValue
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.SettingsCopy
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.readableOn
import com.iannox.kibo.ui.withAlpha

/** A theme the user made: four opaque colors the others come from, and maybe a photo under the keys. */
internal data class OwnTheme(
    val id: Int,
    val name: String,
    val background: Int,
    val keys: Int,
    val text: Int,
    val accent: Int,
    /** Which of [ThemePhotos], 0 for none: the one on show, if it takes [turns] with others. */
    val photo: Long = 0,
    val keyOpacity: Int = OwnThemes.KEY_OPACITY.default,
    /** How much of [background] covers the photo. */
    val veil: Int = OwnThemes.VEIL.default,
    /** Which part of the photo shows. */
    val place: PhotoPlace = PhotoPlace(),
    /** One of [KeyFonts]. */
    val font: Int = KeyFonts.USUAL,
    /** One of [KeySounds]. */
    val sound: Int = KeySounds.USUAL,
    /** What its keys are made of, null for the same as in the other themes. */
    val look: BoxLook? = null,
    /** Null for the same as in the other themes. */
    val shape: KeyShape? = null,
    /** What moves behind its keys while it has no photo: a [Scene] by its number, [Scene.NONE] or [SCENE_AS_OTHERS]. */
    val scene: Int = SCENE_AS_OTHERS,
    val turns: PhotoTurns = PhotoTurns()
) {
    fun palette(hasPhoto: Boolean) = KeyboardPalette(
        background = background,
        keyBg = overPhoto(keys, hasPhoto),
        keyPressed = blend(keys, text, 0.16f),
        keyActionBg = overPhoto(blend(keys, text, 0.1f), hasPhoto),
        keyActionPressed = blend(keys, text, 0.24f),
        keyEnterBg = accent,
        keyEnterPressed = blend(accent, readableOn(accent), 0.16f),
        keyText = text,
        keyEnterText = readableOn(accent),
        borderColor = blend(keys, text, 0.2f),
        popupBg = blend(keys, text, 0.06f),
        // Letters picked for the keys may not show on what is behind them.
        barText = if (contrast(text, background) >= READABLE) text else readableOn(background),
        fadesSpace = false,
        photo = if (hasPhoto) KeyboardPalette.Photo(SavedPhoto(photo), withAlpha(background, veil * 255 / 100), place) else null
    )

    private fun overPhoto(color: Int, hasPhoto: Boolean) = if (hasPhoto) withAlpha(color, keyOpacity * 255 / 100) else color

    val colors get() = ThemeColors(background, keys, text, accent)

    fun withColors(colors: ThemeColors) =
        copy(background = colors.background, keys = colors.keys, text = colors.text, accent = colors.accent)

    /** Its own scene, which the same numbers count for as for a photo. */
    val scenePick get() = Scene.of(scene)?.let { ScenePick(it, 100 - veil, keyOpacity) }

    val isReadable get() = contrast(text, keys) >= READABLE

    companion object {
        const val SCENE_AS_OTHERS = -1

        /** The least WCAG asks between large text and what is under it. */
        private const val READABLE = 3f
    }
}

/** The themes the user made. Which one is on is up to a [ThemeSlot]. Changed one at a time: photos are added off the main thread. */
internal object OwnThemes {
    const val KEY = "own_themes"

    val KEY_OPACITY = Field(20..100, 80, OwnTheme::keyOpacity) { copy(keyOpacity = it) }
    val VEIL = Field(0..90, 40, OwnTheme::veil) { copy(veil = it) }
    /** What a scene shows of itself is what the [VEIL] leaves of it. */
    val SCENE_STRENGTH = Field(10..100, 80, { 100 - it.veil }) { copy(veil = 100 - it) }
    val CLEAR = Field(BoxLook.CLEAR_RANGE, BoxLook.CLEAR_PCT, { it.look?.clearPct ?: BoxLook.CLEAR_PCT }) { copy(look = look?.copy(clearPct = it)) }
    val DEPTH = Field(BoxLook.DEPTH_RANGE, BoxLook.DEPTH_DP, { it.look?.depthDp ?: BoxLook.DEPTH_DP }) { copy(look = look?.copy(depthDp = it)) }
    val BACKDROP = Field(BoxLook.BACKDROP_RANGE, BoxLook.BACKDROP_PCT, { it.look?.backdropPct ?: BoxLook.BACKDROP_PCT }) {
        copy(look = look?.copy(backdropPct = it))
    }
    val FROST = Field(BoxLook.FROST_RANGE, BoxLook.FROST_PCT, { it.look?.frostPct ?: BoxLook.FROST_PCT }) { copy(look = look?.copy(frostPct = it)) }
    val BEND = Field(BoxLook.BEND_RANGE, BoxLook.BEND_PCT, { it.look?.bendPct ?: BoxLook.BEND_PCT }) { copy(look = look?.copy(bendPct = it)) }
    val SECOND = Field(Int.MIN_VALUE..Int.MAX_VALUE, BoxLook.AS_ACCENT, { it.look?.second ?: BoxLook.AS_ACCENT }) { copy(look = look?.copy(second = it)) }

    val RADIUS = KeyboardSettings.KEY_CORNER_RADIUS_DP.let { all ->
        Field(all.min..all.max, all.default, { it.shape?.radiusDp ?: all.default }) { copy(shape = shape?.copy(radiusDp = it)) }
    }
    val GAP = KeyboardSettings.KEY_GAP_DP.let { all ->
        Field(all.min..all.max, all.default, { it.shape?.gapDp ?: all.default }) { copy(shape = shape?.copy(gapDp = it)) }
    }

    /** A number every theme has. */
    class Field(
        private val range: IntRange,
        val default: Int,
        private val read: (OwnTheme) -> Int,
        private val write: OwnTheme.(Int) -> OwnTheme
    ) {
        fun clamp(value: Int?) = (value ?: default).coerceIn(range)

        /** The one of the theme numbered [id]. */
        fun of(id: Int) = object : IntValue {
            override val min = range.first
            override val max = range.last
            override val default = this@Field.default
            override fun get(context: Context) = find(context, id)?.let(read) ?: default
            override fun set(context: Context, value: Int) = change(context, id) { write(clamp(value)) }
        }
    }

    /** The [themes] in [stored], as they are for one [hour]: null if they are always so. */
    private class Read(val stored: String?, val hour: Long?, val themes: List<OwnTheme>)

    // The keyboard looks for the one that is on at every box it draws.
    @Volatile
    private var lastRead = Read(null, null, emptyList())

    /** Each with the photo whose turn it is. */
    fun all(context: Context): List<OwnTheme> {
        val stored = stored(context)
        lastRead.let { if (it.stored == stored && (it.hour == null || it.hour == hourNow())) return it.themes }
        val themes = themesIn(stored)
        val takeTurns = themes.any { it.turns.waiting.isNotEmpty() }
        val now = PhotoTurns.localNow()
        return themes.map { it.at(now) }.also { lastRead = Read(stored, if (takeTurns) now / PhotoTurns.HOUR_MS else null, it) }
    }

    private fun hourNow() = PhotoTurns.localNow() / PhotoTurns.HOUR_MS

    fun stored(context: Context): String? = KiboPrefs.prefs(context).getString(KEY, null)

    private fun themesIn(stored: String?) = stored?.split(ENTRY_SEP)?.mapNotNull(::parse).orEmpty()

    /** Those of [ThemePhotos] that [stored] themes have. */
    fun photosIn(stored: String?): Set<Long> = themesIn(stored).flatMapTo(LinkedHashSet()) { it.photos }

    fun find(context: Context, id: Int): OwnTheme? = all(context).find { it.id == id }

    fun active(context: Context, slot: ThemeSlot): OwnTheme? =
        if (slot.mode.get(context) == ThemeSettings.THEME_OWN) find(context, slot.own.get(context)) else null

    fun select(context: Context, slot: ThemeSlot, theme: OwnTheme) {
        slot.own.set(context, theme.id)
        slot.mode.set(context, ThemeSettings.THEME_OWN)
    }

    /** A new theme that looks like [palette], turned on in [slot]. */
    fun add(context: Context, slot: ThemeSlot, name: String, palette: KeyboardPalette) {
        add(context, slot, OwnTheme(
            id = 0,
            name = cleanEntryField(name),
            background = palette.background,
            keys = opaque(palette.keyBg),
            text = palette.keyText,
            accent = palette.keyEnterBg
        ))
    }

    /** What is kept apart from the themes, by their number. */
    private val looksOfThemes get() = listOf(KeyLights, KeyEffects, GlideTrails)

    /** Adds [theme] under a number of its own, and turns it on in [slot]. */
    @Synchronized
    fun add(context: Context, slot: ThemeSlot, theme: OwnTheme): OwnTheme {
        val themes = all(context)
        val added = theme.copy(id = nextId(themes)).copyTurns { copy(since = turn()) }
        store(context, themes + added)
        select(context, slot, added)
        return added
    }

    /** Adds one that is all as [theme], its lights, effects and trail included, and turns it on in [slot]. */
    fun duplicate(context: Context, slot: ThemeSlot, theme: OwnTheme) {
        val copy = addCopy(context, slot, theme)
        for (looks in looksOfThemes) looks.copyOwnTheme(context, theme.id, copy.id)
    }

    /** Adds [theme] under a name that no other has, and turns it on in [slot]. */
    fun addCopy(context: Context, slot: ThemeSlot, theme: OwnTheme): OwnTheme {
        val taken = all(context).map { it.name }
        return add(context, slot, if (theme.name in taken) theme.copy(name = nameOfCopy(theme.name, taken)) else theme)
    }

    /** The first of "Sea (2)", "Sea (3)" that is not [taken], also for a copy of a copy. */
    private fun nameOfCopy(name: String, taken: List<String>): String {
        val first = name.replace(Regex(""" \(\d+\)$"""), "")
        return generateSequence(2) { it + 1 }.map { "$first ($it)" }.first { it !in taken }
    }

    @Synchronized
    fun change(context: Context, id: Int, edit: OwnTheme.() -> OwnTheme) {
        val themes = all(context)
        val old = themes.find { it.id == id } ?: return
        val new = old.edit().run {
            copyTurns {
                val waiting = if (hasOwnColors) waiting else waiting.map { it.copy(colors = colors) }
                // The one on show keeps its place until the next turn, also if these were made to last another time.
                copy(waiting = waiting, since = turn())
            }
        }
        store(context, themes.map { if (it.id == id) new.copy(name = cleanEntryField(new.name)) else it })
        if (new.photos != old.photos) dropUnusedPhotos(context)
    }

    /** Puts the themes in the [order] of their numbers. */
    @Synchronized
    fun sort(context: Context, order: List<Int>) = store(context, all(context).sortedBy { order.indexOf(it.id) })

    /** A theme that is gone, with all it takes to have it back where it was. */
    private class Deleted(val theme: OwnTheme, val place: Int, val slots: List<ThemeSlot>, val apps: Set<String>, val looks: List<(Int) -> Unit>)

    /** The last one, until [forgetDeleted]. */
    @Volatile
    private var deleted: Deleted? = null

    @Synchronized
    fun delete(context: Context, id: Int) {
        val themes = all(context)
        val place = themes.indexOfFirst { it.id == id }
        if (place == -1) return
        // Every place it is on, or the next theme to get its number would turn up there.
        val slots = ThemeSlot.entries.filter { active(context, it)?.id == id }
        for (slot in slots) slot.mode.set(context, slot.mode.default)
        deleted = Deleted(themes[place], place, slots, AppThemes.forgetOwn(context, id), looksOfThemes.map { it.forgetOwnTheme(context, id) })
        store(context, themes - themes[place])
        dropUnusedPhotos(context)
    }

    /** Brings back the theme deleted last, wherever nothing else was picked in its place. */
    @Synchronized
    fun undoDelete(context: Context) {
        val gone = deleted ?: return
        deleted = null
        val themes = all(context)
        // A theme made meanwhile may have got its number.
        val back = if (themes.none { it.id == gone.theme.id }) gone.theme else gone.theme.copy(id = nextId(themes))
        store(context, themes.toMutableList().apply { add(gone.place.coerceAtMost(size), back) })
        for (slot in gone.slots) if (slot.mode.get(context) == slot.mode.default) select(context, slot, back)
        for (app in gone.apps - AppThemes.all(context).keys) AppThemes.set(context, app, ThemePick(ThemeSettings.THEME_OWN, back.id))
        for (giveBack in gone.looks) giveBack(back.id)
    }

    /** The theme deleted last can no longer come back, nor does its photo have to be kept. */
    fun forgetDeleted(context: Context) {
        if (deleted == null) return
        deleted = null
        dropUnusedPhotos(context)
    }

    private fun nextId(themes: List<OwnTheme>) = (themes.maxOfOrNull { it.id } ?: 0) + 1

    /** Also those of themes an imported backup replaced, or picked as Settings closed; not those the user can still go back to. */
    @Synchronized
    fun dropUnusedPhotos(context: Context) = ThemePhotos.keepOnly(
        context,
        (all(context) + themesIn(SettingsCopy.storage(context).getString(KEY, null)) + listOfNotNull(deleted?.theme)).flatMap { it.photos }
    )

    /** A theme may come from a Kibo that has more sounds. */
    fun soundOf(number: Int?) = number?.takeIf { it in KeySounds.USUAL..KeySounds.LAST } ?: KeySounds.USUAL

    /** A theme may come from a Kibo that has more scenes. */
    fun sceneOf(number: Int?) = number?.takeIf { it in Scene.NONE..Scene.entries.size } ?: OwnTheme.SCENE_AS_OTHERS

    private fun store(context: Context, themes: List<OwnTheme>) {
        KiboPrefs.prefs(context).edit().putString(KEY, themes.joinToString(ENTRY_SEP, transform = ::serialize)).apply()
        ThemePhotos.arrived(themes.flatMap { it.photos })
    }

    /** A theme may come from a Kibo that has more styles. */
    fun lookOf(style: UiStyle?, clearPct: Int?, depthDp: Int?, backdropPct: Int?, second: Int?, frostPct: Int?, bendPct: Int?) = style?.let {
        BoxLook(
            it, CLEAR.clamp(clearPct), DEPTH.clamp(depthDp), BACKDROP.clamp(backdropPct), SECOND.clamp(second), FROST.clamp(frostPct), BEND.clamp(bendPct)
        )
    }

    private const val LOOK_FIELDS = 3
    private const val SHAPE_FIELDS = 3
    private const val NONE = -1

    private fun serialize(theme: OwnTheme) = theme.run {
        // Each of these goes after the others, so one that is not there says so. Only what the theme has: an older Kibo reads no more.
        val glass = look?.takeIf { it.frostPct != BoxLook.FROST_PCT || it.bendPct != BoxLook.BEND_PCT }?.run { listOf(frostPct, bendPct) }.orEmpty()
        val extras = look?.takeIf { it.backdropPct != BoxLook.BACKDROP_PCT || it.second != BoxLook.AS_ACCENT || glass.isNotEmpty() }
            ?.run { listOf(backdropPct, second) + glass }.orEmpty()
        val shape = shape?.run { listOf(radiusDp, gapDp, if (hasBorders) 1 else 0) } ?: if (extras.isEmpty()) emptyList() else List(SHAPE_FIELDS) { NONE }
        val look = look?.run { listOf(style.ordinal, clearPct, depthDp) } ?: if (shape.isEmpty()) emptyList() else List(LOOK_FIELDS) { NONE }
        (listOf(id, name, background, keys, text, accent, photo, keyOpacity, veil, place.percent, font, sound) + look + shape + extras + named()).joinToString(SEP)
    }

    /** What came after the numbers that go by their place, each only if the theme has it. */
    private fun OwnTheme.named() = buildList {
        if (scene != OwnTheme.SCENE_AS_OTHERS) add("scene=$scene")
        if (turns.isHourly) add("hourly=1")
        if (!turns.hasOwnColors) add("same_colors=1")
        if (photo != 0L && place != PhotoPlace.at(place.percent)) add("place=${place.write()}")
        if (turns.waiting.isEmpty()) return@buildList
        add("since=${turns.since}")
        add("photos=" + turns.waiting.joinToString(",") { (photo, colors) -> with(colors) { listOf(photo, background, keys, text, accent) }.joinToString(":") })
        // Apart from the photos, which an older Kibo reads with nothing else to them.
        add("places=" + turns.waiting.joinToString(",") { "${it.photo}:${it.place.write()}" })
    }

    /** The [usual] place is that of all of them, as before each had its own. */
    private fun waitingIn(stored: String?, places: Map<Long, PhotoPlace>, usual: PhotoPlace) = stored?.split(",")?.mapNotNull { entry ->
        val numbers = entry.split(":").mapNotNull(String::toLongOrNull)
        if (numbers.size != 5 || numbers[0] <= 0) return@mapNotNull null
        val (background, keys, text, accent) = numbers.drop(1).map { opaque(it.toInt()) }
        WaitingPhoto(numbers[0], ThemeColors(background, keys, text, accent), places[numbers[0]] ?: usual)
    }.orEmpty().take(PhotoTurns.MOST - 1)

    private fun placesIn(stored: String?): Map<Long, PhotoPlace> = stored.orEmpty().split(",").mapNotNull { entry ->
        val fields = entry.split(":")
        (fields[0].toLongOrNull() ?: return@mapNotNull null) to (PhotoPlace.read(fields.drop(1)) ?: return@mapNotNull null)
    }.toMap()

    /** Null for what is not a theme: it may come from a backup edited by hand. */
    private fun parse(entry: String): OwnTheme? {
        val all = entry.split(SEP)
        // The name may have such a sign too.
        val firstNamed = (10..<all.size).find { '=' in all[it] } ?: all.size
        val fields = all.take(firstNamed)
        val named = all.drop(firstNamed).associate { it.substringBefore('=') to it.substringAfter('=') }
        // The font came later, the sound after it, then the look and the shape, for those with one of their own, and what else a look has.
        if (fields.size !in 10..12 && fields.size !in setOf(15, 18, 20, 22)) return null
        fun number(at: Int) = fields.getOrNull(at)?.toIntOrNull()
        fun color(at: Int) = number(at)?.let(::opaque)
        val oldPlace = number(9)?.let(PhotoPlace::at) ?: PhotoPlace()
        return OwnTheme(
            id = number(0) ?: return null,
            name = fields[1],
            background = color(2) ?: return null,
            keys = color(3) ?: return null,
            text = color(4) ?: return null,
            accent = color(5) ?: return null,
            photo = fields[6].toLongOrNull() ?: 0,
            keyOpacity = KEY_OPACITY.clamp(number(7)),
            veil = VEIL.clamp(number(8)),
            place = named["place"]?.let { PhotoPlace.read(it.split(":")) } ?: oldPlace,
            font = number(10) ?: KeyFonts.USUAL,
            sound = soundOf(number(11)),
            look = lookOf(number(12)?.let(UiStyle.entries::getOrNull), number(13), number(14), number(18), number(19), number(20), number(21)),
            shape = if (fields.size >= 18 && number(15) != NONE) KeyShape(RADIUS.clamp(number(15)), GAP.clamp(number(16)), number(17) == 1) else null,
            scene = sceneOf(named["scene"]?.toIntOrNull()),
            turns = PhotoTurns(
                waitingIn(named["photos"], placesIn(named["places"]), oldPlace), named["since"]?.toLongOrNull() ?: 0, isHourly = "hourly" in named, hasOwnColors = "same_colors" !in named
            )
        )
    }
}
