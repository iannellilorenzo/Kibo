package com.iannox.kibo.keyboard

import android.content.Context
import com.iannox.kibo.panels.Symbols
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.UiStyle

/** How the keyboard looks, how large it is and what it is made of. */
internal object KeyboardSettings : SettingsArea() {
    val KEY_CORNER_RADIUS_DP = int("key_corner_radius_dp", 8, 0..24, SettingsGroup.APPEARANCE)
    /** A [UiStyle], by its place. */
    val KEY_STYLE = int("key_style", 0, 0..UiStyle.entries.lastIndex, SettingsGroup.APPEARANCE)
    /** How strong it is, see [BoxLook]. */
    val KEY_CLEAR_PCT = int("key_clear_pct", BoxLook.CLEAR_PCT, BoxLook.CLEAR_RANGE, SettingsGroup.APPEARANCE)
    val KEY_DEPTH_DP = int("key_depth_dp", BoxLook.DEPTH_DP, BoxLook.DEPTH_RANGE, SettingsGroup.APPEARANCE)
    val KEY_BACKDROP_PCT = int("key_backdrop_pct", BoxLook.BACKDROP_PCT, BoxLook.BACKDROP_RANGE, SettingsGroup.APPEARANCE)
    val KEY_SECOND_COLOR = int("key_second_color", BoxLook.AS_ACCENT, group = SettingsGroup.APPEARANCE)
    val KEY_FROST_PCT = int("key_frost_pct", BoxLook.FROST_PCT, BoxLook.FROST_RANGE, SettingsGroup.APPEARANCE)
    val KEY_BEND_PCT = int("key_bend_pct", BoxLook.BEND_PCT, BoxLook.BEND_RANGE, SettingsGroup.APPEARANCE)
    val KEY_TINT = int("key_tint", BoxLook.NO_TINT, group = SettingsGroup.APPEARANCE)
    /** Whether the light on glass keys goes around as the phone leans. */
    val KEY_LIGHT_TILTS = bool("key_light_tilts", true, SettingsGroup.APPEARANCE)
    val KEY_GAP_DP = int("key_gap_dp", 6, 0..16, SettingsGroup.APPEARANCE)
    val KEY_LABEL_SCALE_PCT = int("key_label_scale_pct", 100, 70..150, SettingsGroup.APPEARANCE)
    val KEYBOARD_BOTTOM_PAD_DP = int("keyboard_bottom_pad_dp", 0, 0..48, SettingsGroup.LAYOUT)
    // Capped at 85% so the side column keeps room for its 48dp buttons on a 360dp-wide phone.
    val ONE_HANDED_WIDTH_PCT = int("one_handed_width_pct", 80, 60..85, SettingsGroup.LAYOUT)

    /** Each row's height relative to "Key row height", bottom-up: space row, then letters, then numbers. */
    val ROW_HEIGHT_PCT = listOf("space", "lower", "middle", "top", "number").map {
        int("row_height_${it}_pct", 100, 60..160, SettingsGroup.LAYOUT)
    }

    internal val KEY_SWIPE_UP_CHOICES = kept("swipe_up_choices", SettingsGroup.APPEARANCE)

    val KEY_HINTS = bool("key_hints", false, SettingsGroup.APPEARANCE)

    val SWIPE_UP_ALTERNATE = bool("swipe_up_alternate", true, SettingsGroup.APPEARANCE)

    val SWIPE_UP_PREVIEW = bool("swipe_up_preview", true, SettingsGroup.APPEARANCE)

    /** Letter to the long-press character picked for its corner, stored as "e=è,q=1". */
    fun getSwipeUpChoices(context: Context): Map<Char, Char> =
        KiboPrefs.prefs(context).getString(KEY_SWIPE_UP_CHOICES, "").orEmpty().split(',')
            .filter { it.length == 3 && it[1] == '=' }
            .associate { it[0] to it[2] }

    /** A null [choice] gives the letter back its default corner character. */
    fun setSwipeUpChoice(context: Context, letter: Char, choice: Char?) {
        val choices = getSwipeUpChoices(context).toMutableMap()
        if (choice == null) choices.remove(letter) else choices[letter] = choice
        KiboPrefs.prefs(context).edit().putString(KEY_SWIPE_UP_CHOICES, choices.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
    }

    fun clearSwipeUpChoices(context: Context) {
        KiboPrefs.prefs(context).edit().remove(KEY_SWIPE_UP_CHOICES).apply()
    }

    val ANIMATIONS = bool("keyboard_animations", true, SettingsGroup.APPEARANCE)

    /** Whether what takes the keys' place comes in by degrees. */
    val PAGE_TRANSITIONS = bool("page_transitions", true, SettingsGroup.APPEARANCE)

    // Device state, not a setting: kept out of backups and group resets.
    val SHARED_ROW_TIP_SHOWN = bool("shared_row_tip_shown", false, group = null, portable = false)

    val ONE_HANDED = bool("one_handed", false, SettingsGroup.LAYOUT)

    val ONE_HANDED_RIGHT = bool("one_handed_right", true, SettingsGroup.LAYOUT)

    /** Whether the words, the tools and the panels keep to the side of the keys too. */
    val ONE_HANDED_WHOLE = bool("one_handed_whole", true, SettingsGroup.LAYOUT)

    val FLOATING = bool("floating", false, SettingsGroup.LAYOUT)

    /** Of the screen's shorter side. */
    val FLOATING_WIDTH_PCT = int("floating_width_pct", 78, 60..95, SettingsGroup.LAYOUT)

    /** Where it floats, in thousandths of the room it has to move in. */
    val FLOATING_X = int("floating_x", 500, 0..1000, SettingsGroup.LAYOUT)
    val FLOATING_Y = int("floating_y", 850, 0..1000, SettingsGroup.LAYOUT)

    const val EMOJI_KEY_NONE = 0
    const val EMOJI_KEY_COMMA = 1
    const val EMOJI_KEY_OWN = 2

    /**
     * Which key opens the emoji panel: none, a long press on the comma, or a key of its own. The
     * toolbar's emoji tool shows by its own switch, whichever is picked.
     */
    val EMOJI_KEY_PLACEMENT = int(
        "emoji_key_placement",
        EMOJI_KEY_COMMA,
        EMOJI_KEY_NONE..EMOJI_KEY_OWN,
        SettingsGroup.EMOJI
    )

    const val NUMPAD_COMPUTER = 0
    const val NUMPAD_PHONE = 1

    /** Which way the numeric pad counts: 7-8-9 on top as on a computer, or 1-2-3 as on a phone. */
    val NUMPAD_LAYOUT = int("numpad_layout", NUMPAD_COMPUTER, NUMPAD_COMPUTER..NUMPAD_PHONE, SettingsGroup.LAYOUT)

    const val NUMPAD_SPACE_NONE = 0
    const val NUMPAD_SPACE_STAYS = 1
    const val NUMPAD_SPACE_RETURNS = 2

    /** Whether the pad opened from the letters has a space, and whether writing one goes back to them. */
    val NUMPAD_SPACE = int("numpad_space", NUMPAD_SPACE_RETURNS, NUMPAD_SPACE_NONE..NUMPAD_SPACE_RETURNS, SettingsGroup.LAYOUT)

    const val DIGIT_SIGNS_NONE = 0
    const val DIGIT_SIGNS_POWERS = 1
    const val DIGIT_SIGNS_LOW_TOO = 2

    /** What holding a digit offers: see [KeyboardLayouts.digitAlternates]. */
    val DIGIT_SIGNS = int("digit_signs", DIGIT_SIGNS_LOW_TOO, DIGIT_SIGNS_NONE..DIGIT_SIGNS_LOW_TOO, SettingsGroup.LAYOUT)

    /** Whether each theme has a [KeyLight] of its own. */
    val KEY_LIGHT_PER_THEME = bool("key_light_per_theme", false, SettingsGroup.APPEARANCE)

    /** Whether they also light up under a glide. */
    val KEY_LIGHT_GLIDE = bool("key_light_glide", true, SettingsGroup.APPEARANCE)

    /** Whether each theme has a [KeyEffect] of its own. */
    val KEY_EFFECT_PER_THEME = bool("key_effect_per_theme", false, SettingsGroup.APPEARANCE)

    val KEY_BORDERS = bool("key_borders", false, SettingsGroup.APPEARANCE)

    val KEY_PREVIEW = bool("key_preview", true, SettingsGroup.APPEARANCE)

    val TOOLBAR_ENABLED = bool("toolbar_enabled", true, SettingsGroup.TOOLBAR)

    val TOOLBAR_MULTI_ROW = bool("toolbar_multi_row", false, SettingsGroup.TOOLBAR)

    /** The toolbar sits in the suggestion row, shown while there is nothing to suggest. */
    val TOOLBAR_SHARED_ROW = bool("toolbar_shared_row", false, SettingsGroup.TOOLBAR)

    /** Whether the toolbar stays over the panels that are [com.iannox.kibo.panels.Panel.isForPicking], which else take its room. */
    val TOOLBAR_OVER_PANELS = bool("toolbar_over_panels", false, SettingsGroup.TOOLBAR)

    /** Whether holding a button of the toolbar runs the tool it has for that, see [ToolbarConfig.heldTools]. */
    val TOOLBAR_HOLD = bool("toolbar_hold", true, SettingsGroup.TOOLBAR)

    /** Whether a finger sliding from the undo button goes back and forth through what was written. */
    val TOOLBAR_UNDO_SLIDE = bool("toolbar_undo_slide", true, SettingsGroup.TOOLBAR)

    /** How long a finger stays on a tool, or on a suggestion, before it counts as holding it. */
    val BAR_HOLD_MS = int("bar_hold_ms", 350, 100..800, SettingsGroup.TOOLBAR)

    val NUMBER_ROW = bool("number_row", false, SettingsGroup.LAYOUT)

    val SYMBOLS_NUMBER_ROW = bool("symbols_number_row", true, SettingsGroup.LAYOUT)

    val KEY_HEIGHT_DP = int("key_height_dp", 52, 38..66, SettingsGroup.LAYOUT)

    val SPLIT_LANDSCAPE = bool("split_landscape", true, SettingsGroup.LAYOUT)

    init {
        CustomLayouts.storedIn.forEach { kept(it, SettingsGroup.LAYOUT) }
        kept(ToolbarConfig.KEY, SettingsGroup.TOOLBAR)
        kept(ToolbarConfig.KEY_BY_APP, SettingsGroup.TOOLBAR)
        kept(ToolbarConfig.KEY_HELD, SettingsGroup.TOOLBAR)
        kept(KeyLights.KEY, SettingsGroup.APPEARANCE)
        kept(KeyEffects.KEY, SettingsGroup.APPEARANCE)
        kept(Symbols.KEY_FAVORITES)
    }
}
