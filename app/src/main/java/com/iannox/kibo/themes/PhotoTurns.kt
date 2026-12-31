package com.iannox.kibo.themes

import android.content.Context
import java.util.TimeZone

/** A photo that waits for its turn, the colors the theme takes with it and which part of it shows. */
internal data class WaitingPhoto(val photo: Long, val colors: ThemeColors, val place: PhotoPlace = PhotoPlace())

/** The photos that take turns in an [OwnTheme] with the one on show, which is the first of the round. */
internal data class PhotoTurns(
    /** In the order they come, after the one on show. */
    val waiting: List<WaitingPhoto> = emptyList(),
    /** The [turn] the one on show got its place in. */
    val since: Long = 0,
    /** Every hour, rather than every day. */
    val isHourly: Boolean = false,
    /** Whether each photo has colors of its own, or all of them the same. */
    val hasOwnColors: Boolean = true
) {
    /** A number that goes up by one as each day or hour starts. */
    fun turn(localMs: Long = localNow()) = localMs / lengthMs

    private val lengthMs get() = if (isHourly) HOUR_MS else DAY_MS

    fun msToTurn(localMs: Long = localNow()) = lengthMs - localMs % lengthMs

    companion object {
        const val HOUR_MS = 60 * 60 * 1000L
        const val DAY_MS = 24 * HOUR_MS

        /** With the one on show: as many as a theme can take. */
        const val MOST = 12

        /** By the clock of the phone, for days to start at midnight. */
        fun localNow(): Long = System.currentTimeMillis().let { it + TimeZone.getDefault().getOffset(it) }

        /** Null while the theme the keyboard wears has no more than one. */
        fun msToTurn(context: Context): Long? {
            val theme = ThemePick.current(context).takeIf { it.mode == ThemeSettings.THEME_OWN } ?: return null
            return OwnThemes.find(context, theme.own)?.turns?.takeIf { it.waiting.isNotEmpty() }?.msToTurn()
        }
    }
}

/** Every photo it has, the one on show first. */
internal val OwnTheme.photos: List<Long> get() = (listOf(photo) + turns.waiting.map { it.photo }) - 0L

/** With the photo whose turn it is at [localMs] on show. Nothing is lost: the others go on waiting. */
internal fun OwnTheme.at(localMs: Long): OwnTheme {
    if (turns.waiting.isEmpty()) return this
    val turn = turns.turn(localMs)
    return forward((turn - turns.since).mod(turns.waiting.size + 1)).copyTurns { copy(since = turn) }
}

/** With [number], one of its [photos], on show from now. */
internal fun OwnTheme.showing(number: Long): OwnTheme = forward(photos.indexOf(number).coerceAtLeast(0))

/** After an [edit] of it as it is with [number] on show, which may have had its turn meanwhile. */
internal fun OwnTheme.changedWith(number: Long, edit: OwnTheme.() -> OwnTheme): OwnTheme =
    if (number == photo) edit() else showing(number).edit().showing(photo)

private fun OwnTheme.forward(steps: Int): OwnTheme {
    if (steps == 0) return this
    return withRound(round.drop(steps) + round.take(steps))
}

/** The one on show and those that come after it. */
private val OwnTheme.round get() = listOf(WaitingPhoto(photo, colors, place)) + turns.waiting

private fun OwnTheme.withRound(round: List<WaitingPhoto>) =
    copy(photo = round[0].photo, place = round[0].place).withColors(round[0].colors).copyTurns { copy(waiting = round.drop(1)) }

/** With its [photos] in the [order] of their numbers, the first of them on show. */
internal fun OwnTheme.arranged(order: List<Long>): OwnTheme =
    if (photo == 0L) this else withRound(round.sortedBy { of -> order.indexOf(of.photo).takeIf { it != -1 } ?: order.size })

internal fun OwnTheme.placeOf(number: Long): PhotoPlace = round.find { it.photo == number }?.place ?: PhotoPlace()

internal fun OwnTheme.withPlace(number: Long, place: PhotoPlace): OwnTheme =
    if (number == photo) copy(place = place) else copyTurns { copy(waiting = waiting.map { if (it.photo == number) it.copy(place = place) else it }) }

/** With one more to wait after all the others: in [its colors][fitting], if each has its own. */
internal fun OwnTheme.withPhoto(number: Long, fitting: ThemeColors?): OwnTheme = when {
    photo == 0L -> copy(photo = number, place = PhotoPlace()).withColors(fitting ?: colors)
    photos.size >= PhotoTurns.MOST -> this
    else -> copyTurns { copy(waiting = waiting + WaitingPhoto(number, fitting?.takeIf { hasOwnColors } ?: colors)) }
}

/** The next one takes the place of the one on show, if that is the one to go. */
internal fun OwnTheme.withoutPhoto(number: Long): OwnTheme = when {
    number != photo -> copyTurns { copy(waiting = waiting.filter { it.photo != number }) }
    turns.waiting.isEmpty() -> copy(photo = 0)
    else -> forward(1).copyTurns { copy(waiting = waiting.dropLast(1)) }
}

internal fun OwnTheme.copyTurns(edit: PhotoTurns.() -> PhotoTurns) = copy(turns = turns.edit())

/** The colors in [matching] that are as dark or as light as the theme is, null if the picture has none. */
internal fun OwnTheme.pickFrom(matching: List<List<ThemeColors>>): ThemeColors? {
    val isLight = ThemeColors.isLight(background)
    return matching.flatten().firstOrNull { ThemeColors.isLight(it.background) == isLight }
}
