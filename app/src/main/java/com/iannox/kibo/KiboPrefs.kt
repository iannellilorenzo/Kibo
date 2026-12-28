package com.iannox.kibo

import android.content.Context
import android.content.SharedPreferences
import com.iannox.kibo.answers.CalendarEvents
import com.iannox.kibo.answers.Dates
import com.iannox.kibo.answers.Reminders
import com.iannox.kibo.answers.TimeZones
import com.iannox.kibo.clipboard.CleanLinks
import com.iannox.kibo.clipboard.ClipAction
import com.iannox.kibo.clipboard.ClipEditActivity
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.emoji.EmojiFavorites
import com.iannox.kibo.emoji.EmojiMixer
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.keyboard.GlideTrail
import com.iannox.kibo.keyboard.GlideTrails
import com.iannox.kibo.keyboard.KeyEffect
import com.iannox.kibo.keyboard.KeyEffects
import com.iannox.kibo.keyboard.KeyGestures
import com.iannox.kibo.keyboard.KeyLight
import com.iannox.kibo.keyboard.KeyLights
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.keyboard.KeysTrackpad
import com.iannox.kibo.keyboard.ToolbarConfig
import com.iannox.kibo.learning.WritingStats
import com.iannox.kibo.panels.Symbols
import com.iannox.kibo.pictures.Retouch
import com.iannox.kibo.qr.QrStyle
import com.iannox.kibo.settings.PerApp
import com.iannox.kibo.settings.SettingsBackup
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Hues
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.Stroke
import com.iannox.kibo.stickers.editor.DrawingSheet
import com.iannox.kibo.stickers.editor.StickerMakerActivity
import com.iannox.kibo.themes.DayHours
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemeHours
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.Languages
import com.iannox.kibo.words.PersonalWords
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.ListLines
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines
import com.iannox.kibo.writing.TextRecovery

/**
 * The settings, and the storage that everything else Kibo keeps shares with them. Lists edited from several
 * threads, here and in [ImportedDictionaries], [PersonalWords] and [com.iannox.kibo.learning.LearnedWords],
 * all lock on this object: loading the dictionaries holds it to read the words as they stand.
 */
object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"
    internal const val SEP = "\u001F"
    internal const val ENTRY_SEP = "\u001E"

    private const val KEY_APPEARANCE_LOCKED = "appearance_locked"
    private const val KEY_TOOLBAR_LOCKED = "toolbar_locked"
    private const val KEY_CLIPBOARD_LOCKED = "clipboard_locked"
    private const val KEY_LAYOUT_LOCKED = "layout_locked"
    private const val KEY_TYPING_LOCKED = "typing_locked"
    private const val KEY_GLIDE_LOCKED = "glide_locked"
    private const val KEY_FEEDBACK_LOCKED = "feedback_locked"

    const val THEME_DARK = 0
    const val THEME_AMOLED = 1
    const val THEME_LIGHT = 2
    const val THEME_DYNAMIC = 3
    /** One of [OwnThemes]. */
    const val THEME_OWN = 4

    /**
     * A stored setting. Its declaration holds the key and default, the Settings page whose reset
     * clears it ([group]; null when no reset should touch it) and whether exported settings carry it
     * ([portable]), so adding a setting cannot forget either list.
     */
    sealed class Setting<T>(
        val key: String,
        val default: T,
        val group: SettingsGroup?,
        val portable: Boolean,
        private val onChange: ((Context, T) -> Unit)?
    ) {
        /** How exported settings store it: 'b'oolean or 'i'nt. */
        internal abstract val type: Char

        abstract fun get(context: Context): T

        protected abstract fun SharedPreferences.Editor.put(value: T): SharedPreferences.Editor

        /** Stores [value], then runs what has to follow the change at once. */
        fun set(context: Context, value: T) {
            prefs(context).edit().put(value).apply()
            onChange?.invoke(context, get(context))
        }
    }

    class BoolSetting internal constructor(
        key: String,
        default: Boolean,
        group: SettingsGroup?,
        portable: Boolean,
        onChange: ((Context, Boolean) -> Unit)?
    ) : Setting<Boolean>(key, default, group, portable, onChange) {
        override val type = 'b'
        override fun get(context: Context): Boolean = prefs(context).getBoolean(key, default)
        override fun SharedPreferences.Editor.put(value: Boolean): SharedPreferences.Editor = putBoolean(key, value)
    }

    /** A number a slider can show and change. */
    interface IntValue {
        val min: Int
        val max: Int
        val default: Int
        fun get(context: Context): Int
        fun set(context: Context, value: Int)
    }

    /** Clamped to [min]..[max] both ways, so an old or imported value never escapes the range. */
    class IntSetting internal constructor(
        key: String,
        default: Int,
        override val min: Int,
        override val max: Int,
        group: SettingsGroup?,
        portable: Boolean,
        onChange: ((Context, Int) -> Unit)?
    ) : Setting<Int>(key, default, group, portable, onChange), IntValue {
        override val type = 'i'
        override fun get(context: Context): Int = prefs(context).getInt(key, default).coerceIn(min, max)
        override fun SharedPreferences.Editor.put(value: Int): SharedPreferences.Editor =
            putInt(key, value.coerceIn(min, max))
    }

    // Declared before every setting: object properties initialize in source order.
    private val settings = ArrayList<Setting<*>>()

    /** Every setting, in declaration order. */
    internal val allSettings: List<Setting<*>> get() = settings

    private fun bool(
        key: String,
        default: Boolean,
        group: SettingsGroup?,
        portable: Boolean = true,
        onChange: ((Context, Boolean) -> Unit)? = null
    ) = BoolSetting(key, default, group, portable, onChange).also { settings.add(it) }

    private fun int(
        key: String,
        default: Int,
        range: IntRange = Int.MIN_VALUE..Int.MAX_VALUE,
        group: SettingsGroup?,
        portable: Boolean = true,
        onChange: ((Context, Int) -> Unit)? = null
    ) = IntSetting(key, default, range.first, range.last, group, portable, onChange).also { settings.add(it) }

    val KEY_CORNER_RADIUS_DP = int("key_corner_radius_dp", 8, 0..24, SettingsGroup.APPEARANCE)
    val KEY_GAP_DP = int("key_gap_dp", 6, 0..16, SettingsGroup.APPEARANCE)
    val KEY_LABEL_SCALE_PCT = int("key_label_scale_pct", 100, 70..150, SettingsGroup.APPEARANCE)
    val KEYBOARD_BOTTOM_PAD_DP = int("keyboard_bottom_pad_dp", 0, 0..48, SettingsGroup.LAYOUT)
    val GLIDE_TRAIL_WIDTH_PCT = int("glide_trail_width_pct", 100, 40..250, SettingsGroup.APPEARANCE)
    /** One of [KeySounds], for every theme without its own. */
    val KEY_SOUND_KIND = int("key_sound_kind", KeySounds.ANDROID, KeySounds.ANDROID..KeySounds.LAST, SettingsGroup.FEEDBACK)
    val KEY_SOUND_VOLUME_PCT = int("key_sound_volume_pct", 40, 5..100, SettingsGroup.FEEDBACK)
    // Capped at 85% so the side column keeps room for its 48dp buttons on a 360dp-wide phone.
    val ONE_HANDED_WIDTH_PCT = int("one_handed_width_pct", 80, 60..85, SettingsGroup.LAYOUT)

    /** Each row's height relative to "Key row height", bottom-up: space row, then letters, then numbers. */
    val ROW_HEIGHT_PCT = listOf("space", "lower", "middle", "top", "number").map {
        int("row_height_${it}_pct", 100, 60..160, SettingsGroup.LAYOUT)
    }

    private const val KEY_SWIPE_UP_CHOICES = "swipe_up_choices"

    val KEY_HINTS = bool("key_hints", false, SettingsGroup.APPEARANCE)

    val SWIPE_UP_ALTERNATE = bool("swipe_up_alternate", true, SettingsGroup.APPEARANCE)

    val SWIPE_UP_PREVIEW = bool("swipe_up_preview", true, SettingsGroup.APPEARANCE)

    /** Letter to the long-press character picked for its corner, stored as "e=è,q=1". */
    fun getSwipeUpChoices(context: Context): Map<Char, Char> =
        prefs(context).getString(KEY_SWIPE_UP_CHOICES, "").orEmpty().split(',')
            .filter { it.length == 3 && it[1] == '=' }
            .associate { it[0] to it[2] }

    /** A null [choice] gives the letter back its default corner character. */
    fun setSwipeUpChoice(context: Context, letter: Char, choice: Char?) {
        val choices = getSwipeUpChoices(context).toMutableMap()
        if (choice == null) choices.remove(letter) else choices[letter] = choice
        prefs(context).edit().putString(KEY_SWIPE_UP_CHOICES, choices.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
    }

    fun clearSwipeUpChoices(context: Context) {
        prefs(context).edit().remove(KEY_SWIPE_UP_CHOICES).apply()
    }

    val ANIMATIONS = bool("keyboard_animations", true, SettingsGroup.APPEARANCE)

    // Device state, not a setting: kept out of backups and group resets.
    val SHARED_ROW_TIP_SHOWN = bool("shared_row_tip_shown", false, group = null, portable = false)

    private const val KEY_INK_EMOJI = "ink_emoji"
    private const val KEY_QR_CENTER = "qr_center"
    private const val KEY_INCOGNITO_UNTIL_MS = "incognito_until_ms"

    /** While on, Kibo learns no words and keeps no copies or picked emoji. A state, so no backup turns it on. */
    val INCOGNITO = bool("incognito", false, group = null, portable = false, onChange = ::markIncognito)

    /** The same, while in one of [PerApp.incognitoApps]. Stored: Kibo may be restarted before another app is entered. */
    val INCOGNITO_IN_APP = bool("incognito_in_app", false, group = null, portable = false, onChange = ::markIncognito)

    private fun markIncognito(context: Context, on: Boolean) =
        prefs(context).edit().putLong(KEY_INCOGNITO_UNTIL_MS, if (on) Long.MAX_VALUE else System.currentTimeMillis()).apply()

    fun isIncognito(context: Context): Boolean = INCOGNITO.get(context) || INCOGNITO_IN_APP.get(context)

    /** Off means off, even where it came on by itself: until that app is entered again. */
    fun toggleIncognito(context: Context) {
        if (isIncognito(context)) {
            INCOGNITO.set(context, false)
            INCOGNITO_IN_APP.set(context, false)
        } else {
            INCOGNITO.set(context, true)
        }
    }

    /** What was copied up to then stays out of the clipboard history, even if first seen later. */
    fun incognitoUntilMs(context: Context): Long =
        if (isIncognito(context)) Long.MAX_VALUE else prefs(context).getLong(KEY_INCOGNITO_UNTIL_MS, 0L)

    val ONE_HANDED = bool("one_handed", false, SettingsGroup.LAYOUT)

    val ONE_HANDED_RIGHT = bool("one_handed_right", true, SettingsGroup.LAYOUT)

    val FLOATING = bool("floating", false, SettingsGroup.LAYOUT)

    /** Of the screen's shorter side. */
    val FLOATING_WIDTH_PCT = int("floating_width_pct", 78, 60..95, SettingsGroup.LAYOUT)

    /** Where it floats, in thousandths of the room it has to move in. */
    val FLOATING_X = int("floating_x", 500, 0..1000, SettingsGroup.LAYOUT)
    val FLOATING_Y = int("floating_y", 850, 0..1000, SettingsGroup.LAYOUT)

    private const val KEY_RECENT_EMOJI = "recent_emoji"
    private const val KEY_EMOJI_TONES = "emoji_tones"
    const val DEFAULT_EMOJI_ABC_COLOR = 0xFF202124.toInt()
    private const val MAX_RECENT_EMOJI = 32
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
        SettingsGroup.LAYOUT
    )

    const val NUMPAD_COMPUTER = 0
    const val NUMPAD_PHONE = 1

    /** Which way the numeric pad counts: 7-8-9 on top as on a computer, or 1-2-3 as on a phone. */
    val NUMPAD_LAYOUT = int("numpad_layout", NUMPAD_COMPUTER, NUMPAD_COMPUTER..NUMPAD_PHONE, SettingsGroup.LAYOUT)

    /** Emoji picked lately, most recent first. */
    fun getRecentEmoji(context: Context): List<String> =
        prefs(context).getString(KEY_RECENT_EMOJI, null).orEmpty().split(' ').filter { it.isNotEmpty() }

    @Synchronized
    fun recordRecentEmoji(context: Context, emoji: String) {
        if (isIncognito(context)) return
        val recent = (listOf(emoji) + getRecentEmoji(context).filter { it != emoji }).take(MAX_RECENT_EMOJI)
        prefs(context).edit().putString(KEY_RECENT_EMOJI, recent.joinToString(" ")).apply()
    }

    /** The skin tone last picked for each emoji, keyed by its default form. */
    fun getEmojiTones(context: Context): Map<String, String> =
        prefs(context).getString(KEY_EMOJI_TONES, null).orEmpty().split(' ').mapNotNull { pair ->
            val parts = pair.split('=')
            if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) parts[0] to parts[1] else null
        }.toMap()

    @Synchronized
    fun setEmojiTone(context: Context, base: String, variant: String) {
        if (isIncognito(context)) return
        // The default form is kept too: picked by hand, it wins over the default skin tone.
        val tones = getEmojiTones(context) + (base to variant)
        prefs(context).edit().putString(KEY_EMOJI_TONES, tones.entries.joinToString(" ") { "${it.key}=${it.value}" }).apply()
    }

    const val STICKERS_MOST_USED = 0
    const val STICKERS_LAST_USED = 1
    val STICKER_ORDER = int("sticker_order", STICKERS_MOST_USED, STICKERS_MOST_USED..STICKERS_LAST_USED, SettingsGroup.LAYOUT)

    /** Whether a single picture picked for a sticker opens [StickerMakerActivity], to change it. */
    val STICKER_TEXT = bool("sticker_text", true, SettingsGroup.LAYOUT)

    /** The same for many picked together, all changed in the same way. */
    val STICKER_MANY = bool("sticker_many", true, SettingsGroup.LAYOUT)

    /** Whether other apps can share pictures to Kibo. */
    val STICKER_SHARE = bool("sticker_share", true, SettingsGroup.LAYOUT) { context, _ -> StickerMakerActivity.syncSharing(context) }

    /** Whether [StickerProjects] are kept, to open a sticker again as it was being made. */
    val STICKER_PROJECTS = bool("sticker_projects", true, SettingsGroup.LAYOUT)

    /** Whether the file of all the stickers has the [StickerTemplates] too, and those the photos and videos in them. Picked as it is saved. */
    val BACKUP_TEMPLATES = bool("backup_templates", true, group = null)
    val BACKUP_TEMPLATE_PHOTOS = bool("backup_template_photos", true, group = null)

    /** Whether a sticker with a sound is sent as the video that has it. */
    val STICKER_SOUND = bool("sticker_sound", true, SettingsGroup.LAYOUT)

    /** Whether stickers can be drawn by hand, on a [DrawingSheet]. */
    val STICKER_DRAW = bool("sticker_draw", true, SettingsGroup.LAYOUT)

    /** Whether the [EmojiFavorites] are over the emoji grid. */
    val EMOJI_FAVORITES_ROW = bool("emoji_favorites_row", true, SettingsGroup.LAYOUT)

    /** Whether two emoji can be put together into a sticker, on an [EmojiMixer]. */
    val EMOJI_MIX = bool("emoji_mix", true, SettingsGroup.LAYOUT)

    // How a sticker is made, picked where it is: no page of settings to reset holds them.
    val STICKER_BORDER_PCT = int("sticker_border_pct", 0, StickerDesign.BORDERS_PCT, group = null)
    val STICKER_BORDER_COLOR = int("sticker_border_color", 0xFFFFFFFF.toInt(), group = null)
    /** 0 for none. */
    val STICKER_BACKGROUND = int("sticker_background", 0, group = null)
    val DRAWING_COLOR = int("drawing_color", 0xFF000000.toInt(), group = null)
    val DRAWING_WIDTH_DP = int("drawing_width_dp", 8, 1..40, group = null)
    val DRAWING_BORDER = bool("drawing_border", true, group = null)
    val INK_COLOR = int("ink_color", 0xFFFF5252.toInt(), group = null)
    val INK_WIDTH_DP = int("ink_width_dp", 8, 2..40, group = null)
    val INK_BRUSH = int("ink_brush", 0, Brush.entries.indices, group = null)
    val INK_GAP_PCT = int("ink_gap_pct", 100, Stroke.GAPS_PCT, group = null)
    val INK_HUES = int("ink_hues", 0, Hues.entries.indices, group = null)
    fun getInkEmoji(context: Context): String = prefs(context).getString(KEY_INK_EMOJI, null) ?: Stroke.USUAL_EMOJI
    fun setInkEmoji(context: Context, emoji: String) = prefs(context).edit().putString(KEY_INK_EMOJI, emoji).apply()

    // Of a [QrStyle].
    val QR_INK = int("qr_ink", 0xFF000000.toInt(), group = null)
    val QR_PAPER = int("qr_paper", 0xFFFFFFFF.toInt(), group = null)
    val QR_ROUND = bool("qr_round", false, group = null)
    /** An emoji, the name of the photo's file, or nothing. */
    fun getQrCenter(context: Context): String = prefs(context).getString(KEY_QR_CENTER, null).orEmpty()
    fun setQrCenter(context: Context, center: String) = prefs(context).edit().putString(KEY_QR_CENTER, center).apply()

    // Of the marks on a [Retouch].
    val RETOUCH_COLOR = int("retouch_color", 0xFFFF5252.toInt(), group = null)
    val RETOUCH_COVER = int("retouch_cover", 0xFF000000.toInt(), group = null)
    val RETOUCH_SIZE = int("retouch_size", 1, Retouch.SIZES.indices, group = null)
    val RUB_WIDTH_DP = int("rub_width_dp", 24, 4..80, group = null)
    val RUB_SOFT_PCT = int("rub_soft_pct", 30, StickerMask.SOFT_PCT, group = null)
    val RUB_GLASS = bool("rub_glass", true, group = null)
    val CAPTION_SIZE_PCT = int("caption_size_pct", 100, StickerLayer.SIZES_PCT, group = null)
    val CAPTION_COLOR = int("caption_color", 0xFFFFFFFF.toInt(), group = null)
    val CAPTION_STYLE = int("caption_style", 0, StickerText.Style.entries.indices, group = null)
    /** 0 for the one that stands out the most. */
    val CAPTION_EDGE_COLOR = int("caption_edge_color", 0, group = null)
    val CAPTION_CAPS = bool("caption_caps", true, group = null)
    val CAPTION_FONT = int("caption_font", StickerText.MEME_FONT, group = null)

    /** Skin tone of emoji none was picked for: 0 for the default yellow, 1 (light) to 5 (dark). */
    val EMOJI_DEFAULT_TONE = int("emoji_default_tone", 0, 0..5, SettingsGroup.LAYOUT)

    /** Background of the emoji panel's selected category; Material You themes take the wallpaper's accent. */
    val EMOJI_TAB_COLOR = int("emoji_tab_color", DEFAULT_SUGGESTION_ACCENT_COLOR, group = SettingsGroup.LAYOUT)

    /** Background of the emoji panel's ABC key, dark in every theme so the way back stands out. */
    val EMOJI_ABC_COLOR = int("emoji_abc_color", DEFAULT_EMOJI_ABC_COLOR, group = SettingsGroup.LAYOUT)

    val KEY_SOUND = bool("key_sound_enabled", false, SettingsGroup.FEEDBACK)

    private const val KEY_ACTIVE_LANGUAGE = "active_language_code"

    fun getActiveLanguage(context: Context): String =
        Languages.normalize(prefs(context).getString(KEY_ACTIVE_LANGUAGE, "IT"))

    /** The dictionaries of every language are loaded already: switching only tells the engine which to use. */
    @Synchronized
    fun setActiveLanguage(context: Context, langCode: String) {
        val language = Languages.normalize(langCode)
        prefs(context).edit().putString(KEY_ACTIVE_LANGUAGE, language).apply()
        syncLanguages(context)
    }

    /** Mask of the languages suggested and corrected together while the keyboard is on one of them. */
    val LANGUAGES_TOGETHER = int(
        "languages_together",
        0,
        0..KrustBridge.LANG_MASK_ALL,
        SettingsGroup.TYPING,
        onChange = { context, _ -> syncLanguages(context) }
    )

    /** Whether switching language in an app keeps it for that app alone. */
    val LANGUAGE_PER_APP = bool("language_per_app", false, SettingsGroup.TYPING) { context, on ->
        if (on) PerApp.setLanguageElsewhere(context, getActiveLanguage(context))
    }

    /** The language of the keyboard, then those written together with it. */
    fun getWritingLanguages(context: Context): List<String> =
        Languages.writtenWith(getActiveLanguage(context), LANGUAGES_TOGETHER.get(context))

    internal fun syncLanguages(context: Context) =
        KrustBridge.safeSetActiveLanguageMask(Languages.mask(getWritingLanguages(context).toSet()))

    // No group: a reset would reload every dictionary.
    val BASE_DICT_ENABLED = bool("base_dict_enabled", true, group = null)

    val SUGGESTIONS_ENABLED = bool("suggestions_enabled", true, SettingsGroup.TYPING)

    val AUTO_CORRECT_ENABLED = bool("auto_correct_enabled", true, SettingsGroup.TYPING)

    /** Whether logins and codes from the password manager show in the suggestion bar. */
    val INLINE_AUTOFILL = bool("inline_autofill", true, SettingsGroup.TYPING)

    /** Whether a word that names an emoji offers it in the suggestion bar. */
    val EMOJI_SUGGESTIONS = bool("emoji_suggestions", true, SettingsGroup.TYPING)

    /** Whether the [StickerWords] offer their stickers in the suggestion bar. */
    val STICKER_SUGGESTIONS = bool("sticker_suggestions", true, SettingsGroup.TYPING)

    /** Whether such a sticker goes in place of its word, when nothing else is written. */
    val STICKER_REPLACES_WORD = bool("sticker_replaces_word", true, SettingsGroup.TYPING)

    /** Whether the suggestion bar works out the sum being written. */
    val SUMS = bool("sums", true, SettingsGroup.TYPING)

    /** Whether the suggestion bar tells the date of a day it takes counting to find, see [Dates]. */
    val DATES = bool("dates", true, SettingsGroup.TYPING)

    /** Whether the suggestion bar tells what time it is here when it is another somewhere else, see [TimeZones]. */
    val TIME_ZONES = bool("time_zones", true, SettingsGroup.TYPING)

    const val LISTS_NEVER = 0
    const val LISTS_BULLETS = 1
    const val LISTS_NUMBERS_TOO = 2

    /** Which lists Enter goes on with, see [ListLines]. */
    val LISTS = int("lists", LISTS_NUMBERS_TOO, LISTS_NEVER..LISTS_NUMBERS_TOO, SettingsGroup.TYPING)

    /** Which buttons of [TextLines] selected lines get. */
    val LINES = TextLines.Action.entries.associateWith { bool("lines_${it.name.lowercase()}", true, SettingsGroup.TYPING) }

    const val ALARMS_NEVER = 0
    const val ALARMS_AS_WRITTEN = 1
    const val ALARMS_CLIPS_TOO = 2

    /** Where [Reminders] are looked for, to set them in the phone's clock. */
    val ALARMS = int("alarms", ALARMS_CLIPS_TOO, ALARMS_NEVER..ALARMS_CLIPS_TOO, SettingsGroup.TYPING)

    /** Whether the clock sets them without coming up. */
    val ALARMS_AT_ONCE = bool("alarms_at_once", true, SettingsGroup.TYPING)

    /** Whether selected text gets buttons for bold, italic and strikethrough, where [TextFormat] knows the app. */
    val QUICK_FORMAT = bool("quick_format", true, SettingsGroup.TYPING)

    /** Whether selected text can be put in letters of [FancyText]. */
    val FANCY_TEXT = bool("fancy_text", true, SettingsGroup.TYPING)

    const val CONVERT_NOTHING = 0
    const val CONVERT_TO_METRIC = 1
    const val CONVERT_BOTH_WAYS = 2

    /** Which measures the suggestion bar puts in the other system. */
    val CONVERSIONS = int("conversions", CONVERT_TO_METRIC, CONVERT_NOTHING..CONVERT_BOTH_WAYS, SettingsGroup.TYPING)

    /** Whether text an app lost or emptied can be put back, see [TextRecovery]. */
    val TEXT_RECOVERY = bool("text_recovery", true, SettingsGroup.TYPING)

    /** Whether Shift, pressed on a word, offers it in another case in the suggestion bar. */
    val SHIFT_WORD_CASE = bool("shift_word_case", true, SettingsGroup.TYPING)

    private const val KEY_AUTO_PAIRS = "auto_pairs"

    /** Brackets and quotes the keyboard can close for you, each as its opening and closing character. */
    val AUTO_PAIRS = listOf("()", "[]", "{}", "<>", "\"\"", "«»", "“”", "``")

    // "<" is as often "less than" and a straight quote as often an inch mark: they start off.
    private const val DEFAULT_AUTO_PAIR_OPENERS = "([{«“"

    /** The pairs from [AUTO_PAIRS] that are on. */
    fun getAutoPairs(context: Context): List<String> {
        val openers = prefs(context).getString(KEY_AUTO_PAIRS, DEFAULT_AUTO_PAIR_OPENERS).orEmpty()
        return AUTO_PAIRS.filter { it[0] in openers }
    }

    fun setAutoPairEnabled(context: Context, pair: String, enabled: Boolean) {
        val openers = getAutoPairs(context).map { it[0] }.toMutableSet()
        if (enabled) openers += pair[0] else openers -= pair[0]
        prefs(context).edit().putString(KEY_AUTO_PAIRS, openers.joinToString("")).apply()
    }

    val UNDO_AUTOCORRECT = bool("undo_autocorrect_backspace", true, SettingsGroup.TYPING)

    /** Whether a word typed right before a swipe is auto-corrected as Space would do. */
    val CORRECT_BEFORE_GLIDE = bool("correct_before_glide", true, SettingsGroup.TYPING)

    /** Whether letters typed without a space may be suggested, and corrected, as two words. */
    val SPLIT_WORDS = bool(
        "split_words",
        true,
        SettingsGroup.TYPING,
        onChange = { _, enabled -> KrustBridge.safeSetSplitWords(enabled) }
    )

    const val APP_LANGUAGE_SYSTEM = 0
    const val APP_LANGUAGE_ENGLISH = 1
    const val APP_LANGUAGE_ITALIAN = 2

    /** The language of Kibo's own text, whatever languages are typed in. */
    val APP_LANGUAGE = int("app_language", APP_LANGUAGE_SYSTEM, APP_LANGUAGE_SYSTEM..APP_LANGUAGE_ITALIAN, group = null)

    /** Whether Kibo's own screens are forced dark with pure black surfaces. */
    val SETTINGS_AMOLED = bool("settings_amoled", false, SettingsGroup.APPEARANCE)

    val DOUBLE_SPACE_PERIOD = bool("double_space_period", true, SettingsGroup.TYPING)

    const val SUGGESTION_HIGHLIGHT_BOLD = 0
    const val SUGGESTION_HIGHLIGHT_ACCENT = 1
    const val DEFAULT_SUGGESTION_ACCENT_COLOR = 0xFF4F8EF7.toInt()

    val SUGGESTION_HIGHLIGHT_MODE = int(
        "suggestion_highlight_mode",
        SUGGESTION_HIGHLIGHT_BOLD,
        SUGGESTION_HIGHLIGHT_BOLD..SUGGESTION_HIGHLIGHT_ACCENT,
        SettingsGroup.TYPING
    )

    val SUGGESTION_ACCENT_COLOR = int(
        "suggestion_accent_color",
        DEFAULT_SUGGESTION_ACCENT_COLOR,
        group = SettingsGroup.TYPING
    )

    /** Whether [WritingStats] counts what is written. No page of settings to reset holds it. */
    val WRITING_STATS = bool("writing_stats_enabled", true, group = null)

    // No group: a reset would stop a recording the user started on purpose.
    val GLIDE_RECORDING = bool("glide_recording_enabled", false, group = null)

    private const val KEY_GLIDE_CALIBRATION = "glide_calibration"
    private const val KEY_GLIDE_CALIBRATION_RESULT = "glide_calibration_result"
    private const val KEY_GLIDE_TUNED_AT = "glide_tuned_at"
    private const val KEY_GLIDE_TUNED_AUTO = "glide_tuned_auto"
    private const val KEY_RECENT_COLORS = "recent_colors"
    private const val MAX_RECENT_COLORS = 8

    /** Glide weights and aim offset fitted to the user's swipes; "" for the defaults. */
    fun getGlideCalibration(context: Context): String =
        prefs(context).getString(KEY_GLIDE_CALIBRATION, "").orEmpty()

    /** The last tuning run, for Settings to show; its spec is "" when the defaults won. */
    fun getGlideCalibrationResult(context: Context): KrustBridge.GlideFit? =
        prefs(context).getString(KEY_GLIDE_CALIBRATION_RESULT, null)?.let(KrustBridge.GlideFit::parse)

    val GLIDE_AUTO_TUNE = bool("glide_auto_tune", true, SettingsGroup.GLIDE)

    val GLIDE_SWIPES_SINCE_TUNE = int("glide_swipes_since_tune", 0, group = null, portable = false)

    /** Colors picked in the color picker, most recent first. */
    fun getRecentColors(context: Context): IntArray =
        prefs(context).getString(KEY_RECENT_COLORS, "").orEmpty()
            .split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }.toIntArray()

    fun addRecentColor(context: Context, color: Int) {
        val recent = (listOf(color) + getRecentColors(context).filter { it != color }).take(MAX_RECENT_COLORS)
        prefs(context).edit()
            .putString(KEY_RECENT_COLORS, recent.joinToString(",") { Integer.toHexString(it) })
            .apply()
    }

    /** When the last tuning run ended, 0 if unknown (runs before 0.29.2 kept no time). */
    fun getGlideTunedAt(context: Context): Long = prefs(context).getLong(KEY_GLIDE_TUNED_AT, 0L)

    /** Words with swipes Kibo misread at the last replay of all of them; -1 before any. */
    val GLIDE_MISREAD_WORDS = int("glide_misread_words", -1, group = SettingsGroup.GLIDE, portable = false)

    fun wasGlideTunedAutomatically(context: Context): Boolean = prefs(context).getBoolean(KEY_GLIDE_TUNED_AUTO, false)

    fun setGlideCalibration(
        context: Context,
        fit: KrustBridge.GlideFit?,
        auto: Boolean = false,
        at: Long = if (fit == null) 0L else System.currentTimeMillis()
    ) {
        prefs(context).edit()
            .putString(KEY_GLIDE_CALIBRATION, fit?.spec.orEmpty())
            .putString(KEY_GLIDE_CALIBRATION_RESULT, fit?.raw)
            .putLong(KEY_GLIDE_TUNED_AT, at)
            .putBoolean(KEY_GLIDE_TUNED_AUTO, auto)
            .apply()
        KrustBridge.safeSetGlideCalibration(fit?.spec.orEmpty())
    }

    /** Reads what [serializeCounts] wrote, in the same order. */
    internal fun parseCounts(stored: String?): LinkedHashMap<String, Int> {
        val map = LinkedHashMap<String, Int>()
        stored?.split(ENTRY_SEP)?.forEach { entry ->
            val countAt = entry.lastIndexOf(SEP)
            val count = entry.substring(countAt + 1).toIntOrNull()
            if (countAt > 0 && count != null) map[entry.substring(0, countAt)] = count
        }
        return map
    }

    // Written after every word, thousands of entries at a time: no string for each of them.
    internal fun serializeCounts(map: Map<String, Int>): String = buildString(map.size * 20) {
        for ((key, count) in map) {
            if (isNotEmpty()) append(ENTRY_SEP)
            append(key).append(SEP).append(count)
        }
    }

    // The separators would split the stored entry apart.
    internal fun cleanEntryField(raw: String): String = raw.trim().replace(SEP, "").replace(ENTRY_SEP, "")

    private var idSeed = System.nanoTime()

    @Synchronized
    internal fun nextId(): Long {
        idSeed += 1L
        return idSeed
    }

    // Kept: getting there builds a new Context each time, and a key press reads several settings.
    @Volatile
    private var storage: SharedPreferences? = null

    internal fun prefs(context: Context): SharedPreferences =
        storage ?: context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .also { storage = it }

    /** SharedPreferences keeps listeners weakly: the caller must hold [listener] while registered. */
    fun registerChangeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(context).registerOnSharedPreferenceChangeListener(listener)

    fun unregisterChangeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener)

    /**
     * Settings carried by [SettingsBackup], with the type they are stored as ('b'oolean, 'i'nt,
     * 's'tring). Learned words, dictionaries, shortcuts and clipboard are user data and stay out.
     * Import checks each value against this type, since a mismatch would make the getter throw.
     */
    internal fun portableSettings(): Map<String, Char> =
        settings.filter { it.portable }.associate { it.key to it.type } +
            SettingsGroup.entries.associate { it.lockKey to 'b' } +
            (CustomLayouts.storedIn + listOf(
                ToolbarConfig.KEY, ToolbarConfig.KEY_BY_APP, KeyGestures.KEY, OwnThemes.KEY, KeyLights.KEY, KeyEffects.KEY, GlideTrails.KEY, Symbols.KEY_FAVORITES, EmojiFavorites.KEY,
                KEY_SWIPE_UP_CHOICES, KEY_AUTO_PAIRS, KEY_RECENT_COLORS, KEY_INK_EMOJI, KEY_QR_CENTER,
                KEY_GLIDE_CALIBRATION, KEY_GLIDE_CALIBRATION_RESULT,
                PerApp.KEY_INCOGNITO_APPS, PerApp.KEY_THEMES
            )).associateWith { 's' }

    fun isGroupLocked(context: Context, group: SettingsGroup): Boolean =
        prefs(context).getBoolean(group.lockKey, false)

    fun setGroupLocked(context: Context, group: SettingsGroup, locked: Boolean) {
        prefs(context).edit().putBoolean(group.lockKey, locked).apply()
    }

    val THEME_MODE = int("theme_mode", THEME_DYNAMIC, THEME_DARK..THEME_OWN, SettingsGroup.APPEARANCE)

    val OWN_THEME = int("own_theme", 0, group = SettingsGroup.APPEARANCE)

    /** Two themes instead, taking turns as [THEME_TURNS] tells: see [ThemeSlot]. */
    val THEME_FOLLOWS_PHONE = bool("theme_follows_phone", false, SettingsGroup.APPEARANCE)

    /** Whether the photo of a theme that can move does. */
    val THEME_MOTION = bool("theme_motion", true, SettingsGroup.APPEARANCE)
    /** Only while a finger is on the keyboard, and a moment longer. */
    val THEME_MOTION_TYPING = bool("theme_motion_typing", false, SettingsGroup.APPEARANCE)
    /** How far the photo of a theme goes as the phone leans; 0 to stay in its place. */
    val THEME_TILT_PCT = int("theme_tilt_pct", 0, 0..100, SettingsGroup.APPEARANCE)
    /** Below this charge it stands still, as it does while the phone saves power; 0 for never. */
    val THEME_MOTION_BATTERY_PCT = int("theme_motion_battery_pct", 20, 0..50, SettingsGroup.APPEARANCE)

    /** With the phone's own light and dark, or by one of [ThemeHours]. */
    val THEME_TURNS = int("theme_turns", ThemeHours.AS_PHONE, ThemeHours.AS_PHONE..ThemeHours.BY_SUN, SettingsGroup.APPEARANCE)
    // In minutes from midnight.
    val THEME_DAY_FROM = int("theme_day_from", 7 * 60, 0 until DayHours.MINUTES, SettingsGroup.APPEARANCE)
    val THEME_NIGHT_FROM = int("theme_night_from", 20 * 60, 0 until DayHours.MINUTES, SettingsGroup.APPEARANCE)
    val THEME_SUN_SHIFT_MIN = int("theme_sun_shift_min", 0, -120..120, SettingsGroup.APPEARANCE)
    val LIGHT_THEME_MODE = int("light_theme_mode", THEME_LIGHT, THEME_DARK..THEME_OWN, SettingsGroup.APPEARANCE)
    val LIGHT_OWN_THEME = int("light_own_theme", 0, group = SettingsGroup.APPEARANCE)
    val DARK_THEME_MODE = int("dark_theme_mode", THEME_DARK, THEME_DARK..THEME_OWN, SettingsGroup.APPEARANCE)
    val DARK_OWN_THEME = int("dark_own_theme", 0, group = SettingsGroup.APPEARANCE)

    /** One of [KeyFonts], for every theme without its own. */
    val KEY_FONT = int("key_font", KeyFonts.KIBO, KeyFonts.KIBO..Int.MAX_VALUE, SettingsGroup.APPEARANCE)

    /** Whether the accents picked by hand never show. */
    fun everyThemeSetsAccent(context: Context): Boolean =
        (ThemeSlot.inUse(context).map { it.pick(context) } + PerApp.themes(context).values).all { it.setsAccent }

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

    val AUTO_CAPS = bool("auto_caps", false, SettingsGroup.TYPING, onChange = { context, _ -> syncToRust(context) })

    val NUMBER_ROW = bool("number_row", false, SettingsGroup.LAYOUT)

    val SYMBOLS_NUMBER_ROW = bool("symbols_number_row", true, SettingsGroup.LAYOUT)

    val KEY_HEIGHT_DP = int("key_height_dp", 52, 38..66, SettingsGroup.LAYOUT)

    val SPLIT_LANDSCAPE = bool("split_landscape", true, SettingsGroup.LAYOUT)

    val BACKSPACE_CHAR_SPEED_MS = int("backspace_char_speed_ms", 45, 15..120, SettingsGroup.FEEDBACK)

    val BACKSPACE_BY_WORD = bool(
        "backspace_by_word",
        false,
        SettingsGroup.FEEDBACK,
        onChange = { context, _ -> syncToRust(context) }
    )

    val BACKSPACE_WORD_SPEED_MS = int("backspace_word_speed_ms", 90, 40..250, SettingsGroup.FEEDBACK)

    /** How far the cursor goes for a finger on the [KeysTrackpad]. */
    val TRACKPAD_SPEED_PCT = int("trackpad_speed_pct", 100, 50..250, SettingsGroup.FEEDBACK)

    val LONG_PRESS_DELAY_MS = int("long_press_delay_ms", 220, 50..300, SettingsGroup.FEEDBACK)

    val NUMPAD_LONG_PRESS_MS = int("numpad_long_press_ms", 280, 100..600, SettingsGroup.FEEDBACK)

    val HAPTIC_ENABLED = bool("haptic_enabled", true, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_DND = bool("haptic_mute_dnd", true, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_VIBRATE = bool("haptic_mute_vibrate", false, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_SILENT = bool("haptic_mute_silent", true, SettingsGroup.FEEDBACK)

    /** A Settings page that locks and resets as a whole; [groupKeys] lists what its reset clears. */
    enum class SettingsGroup(val lockKey: String) {
        APPEARANCE(KEY_APPEARANCE_LOCKED),
        TOOLBAR(KEY_TOOLBAR_LOCKED),
        LAYOUT(KEY_LAYOUT_LOCKED),
        CLIPBOARD(KEY_CLIPBOARD_LOCKED),
        TYPING(KEY_TYPING_LOCKED),
        GLIDE(KEY_GLIDE_LOCKED),
        FEEDBACK(KEY_FEEDBACK_LOCKED)
    }

    private fun groupKeys(group: SettingsGroup): List<String> =
        settings.filter { it.group == group }.map { it.key } + when (group) {
            SettingsGroup.APPEARANCE -> listOf(KEY_SWIPE_UP_CHOICES, KeyLights.KEY, KeyEffects.KEY, PerApp.KEY_THEMES)
            SettingsGroup.LAYOUT -> CustomLayouts.storedIn
            SettingsGroup.TOOLBAR -> listOf(ToolbarConfig.KEY, ToolbarConfig.KEY_BY_APP)
            SettingsGroup.TYPING -> listOf(KEY_AUTO_PAIRS)
            SettingsGroup.GLIDE -> listOf(
                GlideTrails.KEY, KEY_GLIDE_CALIBRATION, KEY_GLIDE_CALIBRATION_RESULT, KEY_GLIDE_TUNED_AT, KEY_GLIDE_TUNED_AUTO
            )
            SettingsGroup.FEEDBACK -> listOf(KeyGestures.KEY)
            SettingsGroup.CLIPBOARD -> emptyList()
        }

    fun resetGroup(context: Context, group: SettingsGroup) {
        prefs(context).edit().apply { groupKeys(group).forEach(::remove) }.apply()
    }

    // Reading the history drops what the new limits no longer allow.
    private val trimClipboard: (Context, Int) -> Unit = { context, _ -> ClipboardHistory.entries(context) }

    /** Whether the suggestion bar offers a text just copied. */
    val CLIPBOARD_SUGGESTION = bool("clipboard_suggestion", true, SettingsGroup.CLIPBOARD)

    /** Whether a copied message offers its codes, links, addresses and numbers by themselves. */
    val CLIPBOARD_PIECES = bool("clipboard_pieces", true, SettingsGroup.CLIPBOARD)

    /** Whether copied pictures are looked at for a QR code, to offer what it says. */
    val CLIPBOARD_CODES = bool("clipboard_codes", true, SettingsGroup.CLIPBOARD)

    /** Whether links are pasted without what [CleanLinks] takes out. */
    val CLEAN_LINKS = bool("clean_links", true, SettingsGroup.CLIPBOARD)
    fun cleanLinks(context: Context, text: String): String = if (CLEAN_LINKS.get(context)) CleanLinks.of(text) else text

    /** Whether a held clip can be opened, called, written to or seen on a map, see [ClipAction]. */
    val CLIP_ACTIONS = bool("clip_actions", true, SettingsGroup.CLIPBOARD)

    const val EVENTS_NEVER = 0
    const val EVENTS_WHEN_HELD = 1
    const val EVENTS_IN_BAR = 2

    /** Where a clip that tells of one of [CalendarEvents] offers to put it in the calendar: in the bar, it does so in its menu too. */
    val CLIP_EVENTS = int("clip_events", EVENTS_IN_BAR, EVENTS_NEVER..EVENTS_IN_BAR, SettingsGroup.CLIPBOARD)

    /** How long an event lasts when nothing tells. */
    val CLIP_EVENT_MINUTES = int("clip_event_minutes", 60, 30..120, SettingsGroup.CLIPBOARD)

    /** Whether a clip can be edited before it is pasted, see [ClipEditActivity]. */
    val CLIP_EDIT = bool("clip_edit", true, SettingsGroup.CLIPBOARD)

    /** Whether what was pasted that way becomes a clip as well. */
    val CLIP_EDIT_KEEP = bool("clip_edit_keep", true, SettingsGroup.CLIPBOARD)

    /** What goes between clips pasted together: one of [CLIPBOARD_JOINTS]. */
    val CLIPBOARD_JOINT = int("clipboard_joint", 0, 0..2, SettingsGroup.CLIPBOARD)
    val CLIPBOARD_JOINTS = listOf("\n", " ", ", ")

    val CLIPBOARD_MAX_ITEMS = int("clipboard_max_items", 20, 1..50, SettingsGroup.CLIPBOARD, onChange = trimClipboard)

    val CLIPBOARD_TTL_MINUTES = int(
        "clipboard_ttl_minutes",
        10,
        1..120,
        SettingsGroup.CLIPBOARD,
        onChange = trimClipboard
    )

    /** Whether it tells for how long clips are kept. */
    fun isClipboardTtlKey(key: String?): Boolean =
        key == CLIPBOARD_TTL_MINUTES.key || key == CLIPBOARD_PINNED_TTL_MINUTES.key || key == ClipFolders.KEY

    val CLIPBOARD_PINNED_TTL_MINUTES = int(
        "clipboard_pinned_ttl_minutes",
        120,
        15..1440,
        SettingsGroup.CLIPBOARD,
        onChange = trimClipboard
    )

    fun syncToRust(context: Context) {
        KrustBridge.updateConfig(
            autoCaps = AUTO_CAPS.get(context),
            backspaceByWord = BACKSPACE_BY_WORD.get(context),
            density = context.resources.displayMetrics.density
        )
        syncLanguages(context)
    }

    val GLIDE_TYPING_ENABLED = bool("glide_typing_enabled", true, SettingsGroup.GLIDE)

    val GLIDE_TRAIL_ENABLED = bool("glide_trail_enabled", true, SettingsGroup.GLIDE)

    // The one every theme shares: see [GlideTrails].
    val GLIDE_TRAIL_STYLE = int("glide_trail_style", GlideTrails.TAPERED, GlideTrails.TAPERED..GlideTrails.SPARKS, SettingsGroup.GLIDE)
    val GLIDE_TRAIL_COLOR = int("glide_trail_color", GlideTrails.DEFAULT_COLOR, group = SettingsGroup.GLIDE)

    /** Whether each theme has a [GlideTrail] of its own. */
    val GLIDE_TRAIL_PER_THEME = bool("glide_trail_per_theme", false, SettingsGroup.GLIDE)
}

/**
 * [current] with the entries of [older] before it, so they are the first to go past [limit]. A key
 * in both keeps its place in [current], its value decided by [pick].
 */
internal fun <V> mergeOlder(current: Map<String, V>, older: Map<String, V>, limit: Int, pick: (V, V) -> V): Map<String, V> {
    val all = LinkedHashMap(older)
    for ((key, here) in current) {
        val there = all.remove(key)
        all[key] = if (there == null) here else pick(here, there)
    }
    return all.entries.toList().takeLast(limit).associate { it.key to it.value }
}
