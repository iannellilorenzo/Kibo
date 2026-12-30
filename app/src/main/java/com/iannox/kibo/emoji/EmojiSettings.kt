package com.iannox.kibo.emoji

import android.content.Context
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.SearchQuery

/** The emoji panel, and the emoji picked in it. */
internal object EmojiSettings : SettingsArea() {
    private const val KEY_RECENT_EMOJI = "recent_emoji"
    private const val KEY_EMOJI_TONES = "emoji_tones"
    const val DEFAULT_EMOJI_ABC_COLOR = 0xFF202124.toInt()
    private const val MAX_RECENT_EMOJI = 32
    private const val KEY_EMOJI_NAMED = "emoji_named"
    private const val MAX_NAMED = 100

    /** Emoji picked lately, most recent first. */
    fun getRecentEmoji(context: Context): List<String> =
        KiboPrefs.prefs(context).getString(KEY_RECENT_EMOJI, null).orEmpty().split(' ').filter { it.isNotEmpty() }

    @Synchronized
    fun recordRecentEmoji(context: Context, emoji: String) {
        // Several in a row, called by a word of theirs, have no cell in the grid.
        if (Incognito.isOn(context) || EmojiFavorites.isSeveral(emoji)) return
        val recent = (listOf(emoji) + getRecentEmoji(context).filter { it != emoji }).take(MAX_RECENT_EMOJI)
        KiboPrefs.prefs(context).edit().putString(KEY_RECENT_EMOJI, recent.joinToString(" ")).apply()
    }

    /** What the user wrote to ask for an emoji, folded, and the one picked for it: the latest first. */
    fun getNamedEmoji(context: Context): List<Pair<String, String>> =
        KiboPrefs.prefs(context).getString(KEY_EMOJI_NAMED, null).orEmpty().split(' ').mapNotNull { pair ->
            pair.split('=').takeIf { it.size == 2 }?.let { (name, emoji) -> name to emoji }
        }

    @Synchronized
    fun recordNamedEmoji(context: Context, asked: String, emoji: String) {
        if (Incognito.isOn(context) || !EMOJI_NAMES_LEARNED.get(context)) return
        val name = SearchQuery.fold(asked)
        val named = (listOf(name to emoji) + getNamedEmoji(context).filter { it.first != name }).take(MAX_NAMED)
        KiboPrefs.prefs(context).edit().putString(KEY_EMOJI_NAMED, named.joinToString(" ") { "${it.first}=${it.second}" }).apply()
    }

    /** Whether the emoji picked for a name comes first the next time. Turned off, it forgets them. */
    val EMOJI_NAMES_LEARNED = bool("emoji_names_learned", true, SettingsGroup.EMOJI) { context, on ->
        if (!on) KiboPrefs.prefs(context).edit().remove(KEY_EMOJI_NAMED).apply()
    }

    /** Whether the emoji picked most for a word comes before the others the user gave it to. Turned off, it forgets them. */
    val EMOJI_PICKED_FIRST = bool("emoji_picked_first", true, SettingsGroup.EMOJI) { context, on ->
        if (!on) EmojiPicks.forget(context)
    }

    /** The skin tone last picked for each emoji, keyed by its default form. */
    fun getEmojiTones(context: Context): Map<String, String> =
        KiboPrefs.prefs(context).getString(KEY_EMOJI_TONES, null).orEmpty().split(' ').mapNotNull { pair ->
            val parts = pair.split('=')
            if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) parts[0] to parts[1] else null
        }.toMap()

    @Synchronized
    fun setEmojiTone(context: Context, base: String, variant: String) {
        if (Incognito.isOn(context)) return
        // The default form is kept too: picked by hand, it wins over the default skin tone.
        val tones = getEmojiTones(context) + (base to variant)
        KiboPrefs.prefs(context).edit().putString(KEY_EMOJI_TONES, tones.entries.joinToString(" ") { "${it.key}=${it.value}" }).apply()
    }

    /** Whether the [EmojiFavorites] are over the emoji grid, once there are some. */
    val EMOJI_FAVORITES_ROW = bool("emoji_favorites_row", true, SettingsGroup.EMOJI)

    const val RECENT_ALL = 0

    /** How many rows of recent emoji come before the others, so that these are in sight as well; [RECENT_ALL] for no limit. */
    val EMOJI_RECENT_ROWS = int("emoji_recent_rows", 1, RECENT_ALL..2, SettingsGroup.EMOJI)

    /** Whether two emoji can be put together into a sticker, on an [EmojiMixer]. */
    val EMOJI_MIX = bool("emoji_mix", true, SettingsGroup.EMOJI)

    /** Whether the emoji and the stickers each have a button that opens the other. */
    val EMOJI_STICKERS_SWITCH = bool("emoji_stickers_switch", true, SettingsGroup.EMOJI)

    const val TABS_WIDE = 0
    const val TABS_ALL_IN_SIGHT = 1

    /** Whether the tabs of the categories are wide enough for a finger, and scroll, or all fit under the emoji. */
    val EMOJI_TABS = int("emoji_tabs", TABS_WIDE, TABS_WIDE..TABS_ALL_IN_SIGHT, SettingsGroup.EMOJI)

    /** Skin tone of emoji none was picked for: 0 for the default yellow, 1 (light) to 5 (dark). */
    val EMOJI_DEFAULT_TONE = int("emoji_default_tone", 0, 0..5, SettingsGroup.EMOJI)

    /** Background of the emoji panel's selected category; Material You themes take the wallpaper's accent. */
    val EMOJI_TAB_COLOR = int("emoji_tab_color", SuggestionSettings.DEFAULT_SUGGESTION_ACCENT_COLOR, group = SettingsGroup.EMOJI)

    /** Background of the emoji panel's ABC key, dark in every theme so the way back stands out. */
    val EMOJI_ABC_COLOR = int("emoji_abc_color", DEFAULT_EMOJI_ABC_COLOR, group = SettingsGroup.EMOJI)

    init {
        kept(EmojiFavorites.KEY)
        kept(EmojiWords.key)
    }
}
