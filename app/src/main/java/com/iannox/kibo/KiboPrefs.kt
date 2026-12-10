package com.iannox.kibo

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Base64

object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"
    private const val SEP = "\u001F"
    private const val ENTRY_SEP = "\u001E"

    private const val KEY_APPEARANCE_LOCKED = "appearance_locked"
    private const val KEY_TOOLBAR_LOCKED = "toolbar_locked"
    private const val KEY_CLIPBOARD_LOCKED = "clipboard_locked"
    private const val KEY_LAYOUT_LOCKED = "layout_locked"
    private const val KEY_TYPING_LOCKED = "typing_locked"
    private const val KEY_GLIDE_LOCKED = "glide_locked"
    private const val KEY_FEEDBACK_LOCKED = "feedback_locked"

    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_KEY_BORDERS = "key_borders"
    private const val KEY_KEY_PREVIEW = "key_preview"

    private const val KEY_TOOLBAR_ENABLED = "toolbar_enabled"
    private const val KEY_TOOLBAR_MULTI_ROW = "toolbar_multi_row"
    private const val KEY_TOOLBAR_SHARED_ROW = "toolbar_shared_row"
    private const val KEY_TOOLBAR_ITEMS = "toolbar_items_v1"

    private const val KEY_AUTO_CAPS = "auto_caps"
    private const val KEY_NUMBER_ROW = "number_row"
    private const val KEY_SYMBOLS_NUMBER_ROW = "symbols_number_row"
    private const val KEY_KEY_HEIGHT_DP = "key_height_dp"
    private const val KEY_SPLIT_LANDSCAPE = "split_landscape"
    private const val KEY_BACKSPACE_CHAR_SPEED_MS = "backspace_char_speed_ms"
    private const val KEY_BACKSPACE_BY_WORD = "backspace_by_word"
    private const val KEY_BACKSPACE_WORD_SPEED_MS = "backspace_word_speed_ms"
    private const val KEY_LONG_PRESS_DELAY_MS = "long_press_delay_ms"
    private const val KEY_NUMPAD_LONG_PRESS_MS = "numpad_long_press_ms"

    private const val KEY_HAPTIC_ENABLED = "haptic_enabled"
    private const val KEY_HAPTIC_MUTE_DND = "haptic_mute_dnd"
    private const val KEY_HAPTIC_MUTE_VIBRATE = "haptic_mute_vibrate"
    private const val KEY_HAPTIC_MUTE_SILENT = "haptic_mute_silent"

    private const val KEY_CUSTOM_SYM1_CHARS = "custom_sym1_chars_v1"
    private const val KEY_CUSTOM_SYM2_CHARS = "custom_sym2_chars_v1"
    private const val KEY_CUSTOM_LETTER_CHARS = "custom_letter_chars_v1"

    private const val KEY_CLIPBOARD_HISTORY = "clipboard_history_v4"
    private const val KEY_CLIPBOARD_MAX_ITEMS = "clipboard_max_items"
    private const val KEY_CLIPBOARD_TTL_MINUTES = "clipboard_ttl_minutes"
    private const val KEY_CLIPBOARD_PINNED_TTL_MINUTES = "clipboard_pinned_ttl_minutes"
    private const val KEY_DELETED_CLIP_KEYS = "clipboard_deleted_keys_v1"
    private const val KEY_LAST_DELETED_AT_MS = "clipboard_last_deleted_at_ms"
    private const val KEY_LAST_SEEN_MEDIA_ID = "clipboard_last_seen_media_id"

    const val MIN_CLIPBOARD_ITEMS = 1
    const val MAX_CLIPBOARD_ITEMS = 50
    const val DEFAULT_CLIPBOARD_ITEMS = 20

    const val MIN_CLIPBOARD_TTL_MIN = 1
    const val MAX_CLIPBOARD_TTL_MIN = 120
    const val DEFAULT_CLIPBOARD_TTL_MIN = 10

    const val MIN_CLIPBOARD_PINNED_TTL_MIN = 15
    const val MAX_CLIPBOARD_PINNED_TTL_MIN = 1440
    const val DEFAULT_CLIPBOARD_PINNED_TTL_MIN = 120

    private const val MAX_CLIPBOARD_TEXT_CHARS = 20_000

    const val THEME_DARK = 0
    const val THEME_AMOLED = 1
    const val THEME_LIGHT = 2
    const val THEME_DYNAMIC = 3

    /** A bounded integer setting: one place holds its key, range and default. */
    class IntSetting(val key: String, val min: Int, val max: Int, val default: Int) {
        fun get(context: Context): Int = prefs(context).getInt(key, default).coerceIn(min, max)
        fun set(context: Context, value: Int) {
            prefs(context).edit().putInt(key, value.coerceIn(min, max)).apply()
        }
    }

    val KEY_CORNER_RADIUS_DP = IntSetting("key_corner_radius_dp", 0, 24, 8)
    val KEY_GAP_DP = IntSetting("key_gap_dp", 0, 16, 6)
    val KEY_LABEL_SCALE_PCT = IntSetting("key_label_scale_pct", 70, 150, 100)
    val KEYBOARD_BOTTOM_PAD_DP = IntSetting("keyboard_bottom_pad_dp", 0, 48, 0)
    val GLIDE_TRAIL_WIDTH_PCT = IntSetting("glide_trail_width_pct", 40, 250, 100)
    val KEY_SOUND_VOLUME_PCT = IntSetting("key_sound_volume_pct", 5, 100, 40)
    // Capped at 85% so the side column keeps room for its 48dp buttons on a 360dp-wide phone.
    val ONE_HANDED_WIDTH_PCT = IntSetting("one_handed_width_pct", 60, 85, 80)

    /** Each row's height relative to "Key row height", bottom-up: space row, then letters, then numbers. */
    val ROW_HEIGHT_PCT = listOf("space", "lower", "middle", "top", "number").map {
        IntSetting("row_height_${it}_pct", 60, 160, 100)
    }

    private const val KEY_KEY_SOUND = "key_sound_enabled"
    private const val KEY_KEY_HINTS = "key_hints"
    private const val KEY_SWIPE_UP_ALTERNATE = "swipe_up_alternate"
    private const val KEY_SWIPE_UP_PREVIEW = "swipe_up_preview"
    private const val KEY_SWIPE_UP_CHOICES = "swipe_up_choices"
    private const val KEY_ANIMATIONS = "keyboard_animations"
    // Device state, not a setting: kept out of backups and group resets.
    private const val KEY_SHARED_ROW_TIP_SHOWN = "shared_row_tip_shown"
    private const val KEY_ONE_HANDED = "one_handed"
    private const val KEY_ONE_HANDED_RIGHT = "one_handed_right"

    fun isKeyHintsEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KEY_HINTS, false)

    fun setKeyHintsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEY_HINTS, enabled).apply()
    }

    fun isSwipeUpAlternateEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SWIPE_UP_ALTERNATE, true)

    fun setSwipeUpAlternateEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SWIPE_UP_ALTERNATE, enabled).apply()
    }

    fun isSwipeUpPreviewEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SWIPE_UP_PREVIEW, true)

    fun setSwipeUpPreviewEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SWIPE_UP_PREVIEW, enabled).apply()
    }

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

    fun isAnimationsEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ANIMATIONS, true)

    fun setAnimationsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANIMATIONS, enabled).apply()
    }

    fun isSharedRowTipShown(context: Context): Boolean = prefs(context).getBoolean(KEY_SHARED_ROW_TIP_SHOWN, false)

    fun setSharedRowTipShown(context: Context) {
        prefs(context).edit().putBoolean(KEY_SHARED_ROW_TIP_SHOWN, true).apply()
    }

    fun isOneHandedEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ONE_HANDED, false)

    fun setOneHandedEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONE_HANDED, enabled).apply()
    }

    fun isOneHandedRight(context: Context): Boolean = prefs(context).getBoolean(KEY_ONE_HANDED_RIGHT, true)

    fun setOneHandedRight(context: Context, right: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONE_HANDED_RIGHT, right).apply()
    }

    private const val KEY_EMOJI_KEY_PLACEMENT = "emoji_key_placement"
    private const val KEY_RECENT_EMOJI = "recent_emoji"
    private const val KEY_EMOJI_TONES = "emoji_tones"
    private const val KEY_EMOJI_TAB_COLOR = "emoji_tab_color"
    private const val KEY_EMOJI_DEFAULT_TONE = "emoji_default_tone"
    private const val KEY_EMOJI_ABC_COLOR = "emoji_abc_color"
    const val DEFAULT_EMOJI_ABC_COLOR = 0xFF202124.toInt()
    private const val MAX_RECENT_EMOJI = 32
    const val EMOJI_KEY_TOOLBAR = 0
    const val EMOJI_KEY_COMMA = 1
    const val EMOJI_KEY_OWN = 2

    /** Where the emoji panel opens from: the toolbar, a long press on the comma, or a key of its own. */
    fun getEmojiKeyPlacement(context: Context): Int =
        prefs(context).getInt(KEY_EMOJI_KEY_PLACEMENT, EMOJI_KEY_COMMA).coerceIn(EMOJI_KEY_TOOLBAR, EMOJI_KEY_OWN)

    fun setEmojiKeyPlacement(context: Context, placement: Int) {
        prefs(context).edit().putInt(KEY_EMOJI_KEY_PLACEMENT, placement.coerceIn(EMOJI_KEY_TOOLBAR, EMOJI_KEY_OWN)).apply()
    }

    /** Emoji picked lately, most recent first. */
    fun getRecentEmoji(context: Context): List<String> =
        prefs(context).getString(KEY_RECENT_EMOJI, null).orEmpty().split(' ').filter { it.isNotEmpty() }

    @Synchronized
    fun recordRecentEmoji(context: Context, emoji: String) {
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
        // The default form is kept too: picked by hand, it wins over the default skin tone.
        val tones = getEmojiTones(context) + (base to variant)
        prefs(context).edit().putString(KEY_EMOJI_TONES, tones.entries.joinToString(" ") { "${it.key}=${it.value}" }).apply()
    }

    /** Skin tone of emoji none was picked for: 0 for the default yellow, 1 (light) to 5 (dark). */
    fun getDefaultEmojiTone(context: Context): Int =
        prefs(context).getInt(KEY_EMOJI_DEFAULT_TONE, 0).coerceIn(0, 5)

    fun setDefaultEmojiTone(context: Context, tone: Int) {
        prefs(context).edit().putInt(KEY_EMOJI_DEFAULT_TONE, tone.coerceIn(0, 5)).apply()
    }

    /** Background of the emoji panel's selected category; Material You themes take the wallpaper's accent. */
    fun getEmojiTabColor(context: Context): Int =
        prefs(context).getInt(KEY_EMOJI_TAB_COLOR, DEFAULT_SUGGESTION_ACCENT_COLOR)

    fun setEmojiTabColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_EMOJI_TAB_COLOR, color).apply()
    }

    /** Background of the emoji panel's ABC key, dark in every theme so the way back stands out. */
    fun getEmojiAbcColor(context: Context): Int =
        prefs(context).getInt(KEY_EMOJI_ABC_COLOR, DEFAULT_EMOJI_ABC_COLOR)

    fun setEmojiAbcColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_EMOJI_ABC_COLOR, color).apply()
    }

    fun isKeySoundEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KEY_SOUND, false)

    fun setKeySoundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEY_SOUND, enabled).apply()
    }

    const val MIN_KEY_HEIGHT_DP = 38
    const val MAX_KEY_HEIGHT_DP = 66
    const val DEFAULT_KEY_HEIGHT_DP = 52

    const val MIN_LONG_PRESS_MS = 50
    const val MAX_LONG_PRESS_MS = 300
    const val DEFAULT_LONG_PRESS_MS = 220

    const val MIN_NUMPAD_LONG_PRESS_MS = 100
    const val MAX_NUMPAD_LONG_PRESS_MS = 600
    const val DEFAULT_NUMPAD_LONG_PRESS_MS = 280

    const val MIN_CHAR_DELETE_MS = 15
    const val MAX_CHAR_DELETE_MS = 120
    const val DEFAULT_CHAR_DELETE_MS = 45

    const val MIN_WORD_DELETE_MS = 40
    const val MAX_WORD_DELETE_MS = 250
    const val DEFAULT_WORD_DELETE_MS = 90

    const val DEFAULT_SYM1_CHARS = "@#€_&-+()/*\"':;!?,.";
    const val DEFAULT_SYM2_CHARS = "~`|•√π÷×§Δ£¢$¥^°={}\\%©®™✓[]<>";

    private const val KEY_SUGGESTIONS_ENABLED = "suggestions_enabled"
    private const val KEY_AUTO_CORRECT_ENABLED = "auto_correct_enabled"
    private const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period"
    private const val KEY_UNDO_AUTOCORRECT = "undo_autocorrect_backspace"
    private const val KEY_CORRECT_BEFORE_GLIDE = "correct_before_glide"
    private const val KEY_SPLIT_WORDS = "split_words"
    private const val KEY_SETTINGS_AMOLED = "settings_amoled"
    private const val KEY_BLOCKED_WORDS = "blocked_words"
    private const val KEY_KEPT_WORDS = "kept_words"
    private const val KEY_LEARNED_WORDS = "learned_words_v1"


    private const val KEY_ACTIVE_LANGUAGE = "active_language_code"
    private const val KEY_BASE_DICT_ENABLED = "base_dict_enabled"
    private const val KEY_IMPORTED_DICTS = "imported_dicts_v2"
    private const val KEY_PERSONAL_WORDS = "personal_words_v1"

    val SUPPORTED_LANGUAGES = listOf("IT", "EN", "ES", "DE", "FR")
    val ALL_LANGUAGES: Set<String> = SUPPORTED_LANGUAGES.toSet()

    data class ImportedDictionary(
        val id: String,
        val displayName: String,
        val fileName: String,
        // Binary .dict: -1 until counted (imports older than 0.11.0), 0 if the engine cannot read it.
        val wordCount: Int,
        val enabled: Boolean,
        val languages: Set<String> = ALL_LANGUAGES
    ) {
        val isBinaryDict: Boolean get() = fileName.endsWith(".dict", ignoreCase = true) || wordCount < 0
    }

    data class PersonalWordEntry(
        val id: String,
        val word: String,
        val languages: Set<String>,
        val shortcut: String = ""
    )

    /** The supported language a locale or language code names ("it_IT", "es"), if any. */
    fun supportedLanguageOf(raw: String?): String? =
        raw?.trim()?.uppercase()?.take(2)?.takeIf { it in SUPPORTED_LANGUAGES }

    fun normalizeLangCode(raw: String?): String = supportedLanguageOf(raw) ?: "IT"

    /** [SUPPORTED_LANGUAGES] is in the engine's bit order: IT = 1, EN = 2, ES = 4, ... */
    fun languageToMask(langCode: String): Int = 1 shl SUPPORTED_LANGUAGES.indexOf(normalizeLangCode(langCode))

    /** Letters with apostrophes only inside them ("l'ho"): what is worth learning as a word. */
    fun isWordSpelling(word: String): Boolean =
        word.isNotEmpty() && word.first().isLetter() && word.last().isLetter() &&
            word.all { it.isLetter() || it == '\'' }

    /**
     * The language a dictionary file is for: an AOSP dictionary names it in its header, a plain
     * word list is taken to be for the keyboard's current language.
     */
    fun dictionaryLanguage(context: Context, bytes: ByteArray): String =
        supportedLanguageOf(KrustBridge.safeBinaryDictionaryLocale(bytes)) ?: getActiveLanguage(context)

    fun languagesToMask(langs: Set<String>): Int {
        var mask = 0
        for (l in langs) {
            mask = mask or languageToMask(l)
        }
        return if (mask == 0) KrustBridge.LANG_MASK_ALL else mask
    }

    fun getActiveLanguage(context: Context): String =
        normalizeLangCode(prefs(context).getString(KEY_ACTIVE_LANGUAGE, "IT"))

    fun setActiveLanguage(context: Context, langCode: String) {
        prefs(context).edit().putString(KEY_ACTIVE_LANGUAGE, normalizeLangCode(langCode)).apply()
    }

    fun isBaseDictionaryEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BASE_DICT_ENABLED, true)

    fun setBaseDictionaryEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BASE_DICT_ENABLED, enabled).apply()
    }

    fun getDictionariesDir(context: Context): File {
        val dir = File(context.createDeviceProtectedStorageContext().filesDir, "dictionaries")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun parseLanguagesSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank() || raw.equals("ALL", ignoreCase = true)) {
            return ALL_LANGUAGES
        }
        val set = raw.split(',', '-').mapNotNull { token ->
            val clean = token.trim().uppercase().take(2)
            if (clean in SUPPORTED_LANGUAGES) clean else null
        }.toSet()
        return if (set.isEmpty()) ALL_LANGUAGES else set
    }

    fun getImportedDictionaries(context: Context): MutableList<ImportedDictionary> {
        val sp = prefs(context)
        val raw = sp.getString(KEY_IMPORTED_DICTS, null) ?: sp.getString("imported_dicts_v1", null)
        ?: return mutableListOf()
        val list = ArrayList<ImportedDictionary>()
        val dir = getDictionariesDir(context)
        var dirty = false

        for (chunk in raw.split(ENTRY_SEP)) {
            val parts = chunk.split(SEP)
            if (parts.size < 5) {
                dirty = true
                continue
            }
            val id = parts[0]
            val name = parts[1]
            val fileName = parts[2]
            val count = parts[3].toIntOrNull() ?: 0
            val enabled = parts[4] == "1"
            val langs = if (parts.size >= 6) parseLanguagesSet(parts[5]) else ALL_LANGUAGES
            if (!File(dir, fileName).exists()) {
                dirty = true
                continue
            }
            list.add(ImportedDictionary(id, name, fileName, count, enabled, langs))
        }
        if (dirty || sp.contains("imported_dicts_v1")) {
            saveImportedDictionaries(context, list)
            sp.edit().remove("imported_dicts_v1").apply()
        }
        return list
    }

    private fun saveImportedDictionaries(context: Context, list: List<ImportedDictionary>) {
        if (list.isEmpty()) {
            prefs(context).edit().remove(KEY_IMPORTED_DICTS).apply()
            return
        }
        val serialized = list.joinToString(ENTRY_SEP) { d ->
            val langsStr = d.languages.joinToString(",")
            "${d.id}$SEP${d.displayName}$SEP${d.fileName}$SEP${d.wordCount}$SEP${if (d.enabled) "1" else "0"}$SEP$langsStr"
        }
        prefs(context).edit().putString(KEY_IMPORTED_DICTS, serialized).apply()
    }

    private fun isBinaryLatinImeDict(displayName: String, rawBytes: ByteArray): Boolean {
        if (displayName.endsWith(".dict", ignoreCase = true)) return true
        if (rawBytes.size < 4) return false
        val b0 = rawBytes[0].toInt() and 0xFF
        val b1 = rawBytes[1].toInt() and 0xFF
        val b2 = rawBytes[2].toInt() and 0xFF
        val b3 = rawBytes[3].toInt() and 0xFF
        // AOSP BinaryDictionary magic numbers (v2+ and the legacy v1)
        return (b0 == 0x9B && b1 == 0xC1 && b2 == 0x3A && b3 == 0xFE) ||
                (b0 == 0x78 && b1 == 0xB1)
    }

    @Synchronized
    fun importDictionaryBytes(
        context: Context,
        rawBytes: ByteArray,
        displayName: String,
        languages: Set<String>
    ): ImportedDictionary? {
        return try {
            // Unique even for several imports in the same millisecond, as a settings restore does.
            val id = nextClipboardId().toString()
            if (rawBytes.isEmpty()) return null

            val safeName = displayName
                .replace(SEP, "_")
                .replace(ENTRY_SEP, "_")
                .ifBlank { "Dictionary $id" }

            if (isBinaryLatinImeDict(displayName, rawBytes)) {
                val words = KrustBridge.safeCountBinaryDictionary(rawBytes)
                if (words <= 0) return null
                val fileName = "dict_$id.dict"
                val outFile = File(getDictionariesDir(context), fileName)
                outFile.writeBytes(rawBytes)
                val entry = ImportedDictionary(
                    id = id,
                    displayName = safeName,
                    fileName = fileName,
                    wordCount = words,
                    enabled = true,
                    languages = languages.ifEmpty { ALL_LANGUAGES }
                )
                val current = getImportedDictionaries(context)
                current.add(entry)
                saveImportedDictionaries(context, current)
                return entry
            }

            val fileName = "dict_$id.txt"
            val outFile = File(getDictionariesDir(context), fileName)
            var validWordLines = 0

            val detectedCharset = when {
                rawBytes.size >= 2 && rawBytes[0] == 0xFF.toByte() && rawBytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
                rawBytes.size >= 2 && rawBytes[0] == 0xFE.toByte() && rawBytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
                else -> Charsets.UTF_8
            }
            val decoder = detectedCharset.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)
            val decodedText = decoder.decode(java.nio.ByteBuffer.wrap(rawBytes)).toString()

            outFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                decodedText.lineSequence().forEach { line ->
                    val trimmed = line.trim().removePrefix("\uFEFF")
                    if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                        writer.write(trimmed)
                        writer.newLine()
                        validWordLines++
                    }
                }
            }

            if (validWordLines == 0) {
                outFile.delete()
                return null
            }

            val entry = ImportedDictionary(
                id = id,
                displayName = safeName,
                fileName = fileName,
                wordCount = validWordLines,
                enabled = true,
                languages = languages.ifEmpty { ALL_LANGUAGES }
            )
            val current = getImportedDictionaries(context)
            current.add(entry)
            saveImportedDictionaries(context, current)
            entry
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    fun setImportedDictionaryLanguages(context: Context, id: String, languages: Set<String>) {
        val current = getImportedDictionaries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        current[idx] = current[idx].copy(languages = languages.ifEmpty { ALL_LANGUAGES })
        saveImportedDictionaries(context, current)
    }

    @Synchronized
    fun setImportedDictionaryWordCount(context: Context, id: String, wordCount: Int) {
        val current = getImportedDictionaries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1 || current[idx].wordCount == wordCount) return
        current[idx] = current[idx].copy(wordCount = wordCount)
        saveImportedDictionaries(context, current)
    }

    @Synchronized
    fun toggleImportedDictionary(context: Context, id: String) {
        val current = getImportedDictionaries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        val item = current[idx]
        current[idx] = item.copy(enabled = !item.enabled)
        saveImportedDictionaries(context, current)
    }

    @Synchronized
    fun deleteImportedDictionary(context: Context, id: String) {
        val current = getImportedDictionaries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        val removed = current.removeAt(idx)
        File(getDictionariesDir(context), removed.fileName).delete()
        saveImportedDictionaries(context, current)
    }

    fun getPersonalWords(context: Context): MutableList<PersonalWordEntry> {
        val raw = prefs(context).getString(KEY_PERSONAL_WORDS, null) ?: return mutableListOf()
        val list = ArrayList<PersonalWordEntry>()
        for (chunk in raw.split(ENTRY_SEP)) {
            val parts = chunk.split(SEP, limit = 4)
            if (parts.size < 3) continue
            val id = parts[0]
            val word = parts[1]
            val langs = parseLanguagesSet(parts[2])
            val shortcut = if (parts.size >= 4) parts[3].trim() else ""
            if (word.isNotEmpty()) {
                list.add(PersonalWordEntry(id, word, langs, shortcut))
            }
        }
        return list
    }

    // The separators would split the stored entry apart.
    private fun cleanEntryField(raw: String): String = raw.trim().replace(SEP, "").replace(ENTRY_SEP, "")

    private fun savePersonalWords(context: Context, list: List<PersonalWordEntry>) {
        if (list.isEmpty()) {
            prefs(context).edit().remove(KEY_PERSONAL_WORDS).apply()
            return
        }
        val serialized = list.joinToString(ENTRY_SEP) { p ->
            "${p.id}$SEP${p.word}$SEP${p.languages.joinToString(",")}$SEP${p.shortcut}"
        }
        prefs(context).edit().putString(KEY_PERSONAL_WORDS, serialized).apply()
    }

    @Synchronized
    fun addOrUpdatePersonalWord(
        context: Context,
        rawWord: String,
        languages: Set<String> = ALL_LANGUAGES,
        rawShortcut: String = ""
    ): PersonalWordEntry? {
        val clean = rawWord.trim()
        if (clean.isEmpty()) return null
        val cleanShortcut = cleanEntryField(rawShortcut)
        val targetLangs = languages.ifEmpty { ALL_LANGUAGES }
        val current = getPersonalWords(context)
        current.removeAll { it.word.equals(clean, ignoreCase = true) }
        val entry = PersonalWordEntry(
            id = nextClipboardId().toString(),
            word = clean,
            languages = targetLangs,
            shortcut = cleanShortcut
        )
        current.add(0, entry)
        savePersonalWords(context, current)
        return entry
    }

    @Synchronized
    fun deletePersonalWord(context: Context, id: String) {
        val current = getPersonalWords(context)
        if (current.removeAll { it.id == id }) {
            savePersonalWords(context, current)
        }
    }

    fun matchPersonalShortcut(context: Context, typedToken: String, activeLang: String): PersonalWordEntry? {
        val clean = typedToken.trim()
        if (clean.isEmpty()) return null
        val normalizedLang = normalizeLangCode(activeLang)
        return getPersonalWords(context).firstOrNull {
            it.shortcut.isNotEmpty() &&
                    normalizedLang in it.languages &&
                    it.shortcut.equals(clean, ignoreCase = true)
        }
    }

    fun exportPersonalWordsTsv(context: Context): String =
        getPersonalWords(context).joinToString("\n") { entry ->
            val langTag = if (entry.languages.size >= SUPPORTED_LANGUAGES.size) {
                "ALL"
            } else {
                entry.languages.joinToString(",")
            }
            "${entry.word}\t${entry.shortcut}\t$langTag"
        }

    @Synchronized
    fun importPersonalWordsFromUri(
        context: Context,
        uri: Uri,
        defaultLanguages: Set<String> = ALL_LANGUAGES
    ): Int {
        val fallbackLangs = defaultLanguages.ifEmpty { ALL_LANGUAGES }
        val current = getPersonalWords(context)
        var added = 0
        try {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                reader.forEachLine { line ->
                    val trimmed = line.trim().removePrefix("\uFEFF")
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachLine
                    val tsvParts = trimmed.split('\t')
                    val wordToken: String
                    val shortcutToken: String
                    val lineLangs: Set<String>
                    if (tsvParts.size >= 2) {
                        wordToken = tsvParts[0].trim()
                        shortcutToken = tsvParts.getOrNull(1)?.trim().orEmpty()
                        val rawLang = tsvParts.getOrNull(2)?.trim()
                        lineLangs = if (!rawLang.isNullOrEmpty()) parseLanguagesSet(rawLang) else fallbackLangs
                    } else {
                        wordToken = trimmed.split(Regex("[\\s,;]+"), limit = 2).firstOrNull()?.trim().orEmpty()
                        shortcutToken = ""
                        lineLangs = fallbackLangs
                    }
                    if (wordToken.isNotEmpty()) {
                        current.removeAll { it.word.equals(wordToken, ignoreCase = true) }
                        current.add(
                            0,
                            PersonalWordEntry(
                                id = nextClipboardId().toString(),
                                word = wordToken,
                                languages = lineLangs,
                                shortcut = shortcutToken
                            )
                        )
                        added++
                    }
                }
            }
            if (added > 0) {
                savePersonalWords(context, current)
            }
        } catch (_: Throwable) {
        }
        return added
    }

    fun isSuggestionsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SUGGESTIONS_ENABLED, true)

    fun setSuggestionsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SUGGESTIONS_ENABLED, enabled).apply()
    }

    fun isAutoCorrectEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CORRECT_ENABLED, true)

    fun setAutoCorrectEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CORRECT_ENABLED, enabled).apply()
    }

    private const val KEY_EMOJI_SUGGESTIONS = "emoji_suggestions"

    /** Whether a word that names an emoji offers it in the suggestion bar. */
    fun isEmojiSuggestionsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EMOJI_SUGGESTIONS, true)

    fun setEmojiSuggestionsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EMOJI_SUGGESTIONS, enabled).apply()
    }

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

    fun isUndoAutoCorrectEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_UNDO_AUTOCORRECT, true)

    fun setUndoAutoCorrectEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_UNDO_AUTOCORRECT, enabled).apply()
    }

    /** Whether a word typed right before a swipe is auto-corrected as Space would do. */
    fun isCorrectBeforeGlideEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CORRECT_BEFORE_GLIDE, true)

    fun setCorrectBeforeGlideEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CORRECT_BEFORE_GLIDE, enabled).apply()
    }

    /** Whether letters typed without a space may be suggested, and corrected, as two words. */
    fun isSplitWordsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPLIT_WORDS, true)

    fun setSplitWordsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPLIT_WORDS, enabled).apply()
        KrustBridge.safeSetSplitWords(enabled)
    }

    /** Whether Kibo's own screens are forced dark with pure black surfaces. */
    fun isSettingsAmoledEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SETTINGS_AMOLED, false)

    fun setSettingsAmoledEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SETTINGS_AMOLED, enabled).apply()
    }

    fun isDoubleSpacePeriodEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DOUBLE_SPACE_PERIOD, true)

    fun setDoubleSpacePeriodEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DOUBLE_SPACE_PERIOD, enabled).apply()
    }

    private const val KEY_SUGGESTION_HIGHLIGHT_MODE = "suggestion_highlight_mode"
    private const val KEY_SUGGESTION_ACCENT_COLOR = "suggestion_accent_color"

    const val SUGGESTION_HIGHLIGHT_BOLD = 0
    const val SUGGESTION_HIGHLIGHT_ACCENT = 1
    const val DEFAULT_SUGGESTION_ACCENT_COLOR = 0xFF4F8EF7.toInt()

    fun getSuggestionHighlightMode(context: Context): Int =
        prefs(context).getInt(KEY_SUGGESTION_HIGHLIGHT_MODE, SUGGESTION_HIGHLIGHT_BOLD)
            .coerceIn(SUGGESTION_HIGHLIGHT_BOLD, SUGGESTION_HIGHLIGHT_ACCENT)

    fun setSuggestionHighlightMode(context: Context, mode: Int) {
        prefs(context).edit()
            .putInt(
                KEY_SUGGESTION_HIGHLIGHT_MODE,
                mode.coerceIn(SUGGESTION_HIGHLIGHT_BOLD, SUGGESTION_HIGHLIGHT_ACCENT)
            )
            .apply()
    }

    fun getSuggestionAccentColor(context: Context): Int =
        prefs(context).getInt(KEY_SUGGESTION_ACCENT_COLOR, DEFAULT_SUGGESTION_ACCENT_COLOR)

    fun setSuggestionAccentColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_SUGGESTION_ACCENT_COLOR, color).apply()
    }

    /** A word the user writes: how strongly it is learned and in which languages it was written. */
    data class LearnedWord(val freq: Int, val languages: Set<String>) {
        /**
         * A word typed and left as it is only reaches the engine the second time, as on Gboard:
         * a typo that slipped past autocorrect once must not become a word autocorrect keeps.
         * Picking a word on purpose (from the bar, or by undoing a correction) is enough at once.
         */
        val confirmed get() = freq >= CONFIRMED_LEARNED_FREQ
    }

    private const val NEW_LEARNED_FREQ = 400
    private const val CONFIRMED_LEARNED_FREQ = 550

    /** Least recently reinforced first. */
    fun getLearnedWords(context: Context): Map<String, LearnedWord> {
        val raw = prefs(context).getString(KEY_LEARNED_WORDS, null) ?: return emptyMap()
        val result = LinkedHashMap<String, LearnedWord>()
        for (entry in raw.split(ENTRY_SEP)) {
            val parts = entry.split(SEP)
            val freq = parts.getOrNull(1)?.toIntOrNull() ?: continue
            // Words learned before their language was recorded count in every language.
            if (parts[0].isNotEmpty()) result[parts[0]] = LearnedWord(freq, parseLanguagesSet(parts.getOrNull(2)))
        }
        return result
    }

    private fun serializeLearnedWords(words: Map<String, LearnedWord>): String =
        words.entries.joinToString(ENTRY_SEP) { (word, learned) ->
            "$word$SEP${learned.freq}$SEP${learned.languages.joinToString(",")}"
        }

    /** Learns [rawWord] in the active language, where it alone will be suggested and glided. */
    @Synchronized
    fun recordLearnedWord(context: Context, rawWord: String, boost: Int = 250) {
        val clean = KrustBridge.safeLearnableWord(rawWord.trim().lowercase())
        if (clean.length < 2 || !isWordSpelling(clean)) return

        val current = LinkedHashMap(getLearnedWords(context))
        val previous = current.remove(clean)
        val learned = LearnedWord(
            freq = ((previous?.freq ?: NEW_LEARNED_FREQ) + boost).coerceAtMost(25_000),
            languages = previous?.languages.orEmpty() + getActiveLanguage(context)
        )
        current[clean] = learned

        // Keep the 300 most recently reinforced words
        val trimmed = current.entries.toList().takeLast(300).associate { it.key to it.value }
        prefs(context).edit().putString(KEY_LEARNED_WORDS, serializeLearnedWords(trimmed)).apply()

        if (!learned.confirmed) return
        // The engine gets the whole frequency once, as a reload would, then each boost.
        KrustBridge.safeLearnWord(clean, if (previous?.confirmed == true) boost else learned.freq)
    }

    private const val KEY_GLIDE_RECORDING = "glide_recording_enabled"

    fun isGlideRecordingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GLIDE_RECORDING, false)

    fun setGlideRecordingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GLIDE_RECORDING, enabled).apply()
    }

    private const val KEY_GLIDE_CALIBRATION = "glide_calibration"
    private const val KEY_GLIDE_CALIBRATION_RESULT = "glide_calibration_result"
    private const val KEY_GLIDE_AUTO_TUNE = "glide_auto_tune"
    private const val KEY_GLIDE_SWIPES_SINCE_TUNE = "glide_swipes_since_tune"
    private const val KEY_GLIDE_TUNED_AT = "glide_tuned_at"
    private const val KEY_GLIDE_TUNED_AUTO = "glide_tuned_auto"
    private const val KEY_GLIDE_MISREAD_WORDS = "glide_misread_words"
    private const val KEY_RECENT_COLORS = "recent_colors"
    private const val MAX_RECENT_COLORS = 8

    /** Glide weights and aim offset fitted to the user's swipes; "" for the defaults. */
    fun getGlideCalibration(context: Context): String =
        prefs(context).getString(KEY_GLIDE_CALIBRATION, "").orEmpty()

    /** The last tuning run, for Settings to show; its spec is "" when the defaults won. */
    fun getGlideCalibrationResult(context: Context): KrustBridge.GlideFit? =
        prefs(context).getString(KEY_GLIDE_CALIBRATION_RESULT, null)?.let(KrustBridge.GlideFit::parse)

    fun isGlideAutoTuneEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GLIDE_AUTO_TUNE, true)

    fun setGlideAutoTuneEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GLIDE_AUTO_TUNE, enabled).apply()
    }

    fun getGlideSwipesSinceTune(context: Context): Int =
        prefs(context).getInt(KEY_GLIDE_SWIPES_SINCE_TUNE, 0)

    fun setGlideSwipesSinceTune(context: Context, count: Int) {
        prefs(context).edit().putInt(KEY_GLIDE_SWIPES_SINCE_TUNE, count).apply()
    }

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
    fun getGlideMisreadWords(context: Context): Int = prefs(context).getInt(KEY_GLIDE_MISREAD_WORDS, -1)

    fun setGlideMisreadWords(context: Context, count: Int) {
        prefs(context).edit().putInt(KEY_GLIDE_MISREAD_WORDS, count).apply()
    }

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

    private const val KEY_WORD_HISTORY = "word_history_v1"
    // Keeps the persisted string around 60 KB; the least recently used pairs go first.
    private const val MAX_WORD_HISTORY_PAIRS = 3000

    // Parsed once per process, so recording a word does not re-parse the whole history.
    private var wordHistoryCache: LinkedHashMap<String, Int>? = null

    /**
     * Keys are `language + SEP + prev + SEP + word`, ordered from least to most recently used.
     * Pairs recorded before languages were tracked have no language part and count in every language.
     */
    private fun wordHistory(context: Context): LinkedHashMap<String, Int> {
        wordHistoryCache?.let { return it }
        val map = LinkedHashMap<String, Int>()
        prefs(context).getString(KEY_WORD_HISTORY, null)?.split(ENTRY_SEP)?.forEach { entry ->
            val countAt = entry.lastIndexOf(SEP)
            val count = entry.substring(countAt + 1).toIntOrNull()
            if (countAt > 0 && count != null) map[entry.substring(0, countAt)] = count
        }
        wordHistoryCache = map
        return map
    }

    private class HistoryPair(val language: String?, val prev: String, val word: String)

    private fun parseHistoryKey(key: String): HistoryPair {
        val parts = key.split(SEP)
        return if (parts.size >= 3) {
            HistoryPair(parts[0], parts[1], parts[2])
        } else {
            HistoryPair(null, parts[0], parts.getOrElse(1) { "" })
        }
    }

    /** `prev\tword\tcount\tlanguage mask` lines for [KrustBridge.safeLoadWordHistory]. */
    @Synchronized
    fun getWordHistoryTsv(context: Context): String = buildString {
        for ((key, count) in wordHistory(context)) {
            val pair = parseHistoryKey(key)
            val mask = pair.language?.let(::languageToMask) ?: KrustBridge.LANG_MASK_ALL
            append(pair.prev).append('\t').append(pair.word).append('\t')
                .append(count).append('\t').append(mask).append('\n')
        }
    }

    /**
     * Counts [word] as committed right after [prevWord] ("" at the start of a sentence).
     * A negative [delta] retracts a word the user rejected just after the keyboard wrote it.
     */
    @Synchronized
    fun recordWordHistory(context: Context, prevWord: String, word: String, delta: Int) {
        val w = KrustBridge.safeLearnableWord(word.trim().lowercase())
        if (w.length < 2 || !isWordSpelling(w)) return
        // Kept as written: glide decoding looks the pair up by the raw word before the cursor.
        val p = prevWord.trim().lowercase()
        val map = wordHistory(context)
        val languageKey = getActiveLanguage(context) + SEP + p + SEP + w
        val legacyKey = p + SEP + w
        // A rejection must also retract a pair counted before languages were recorded, or it
        // comes back on the next history load.
        val key = if (delta < 0 && languageKey !in map && legacyKey in map) legacyKey else languageKey
        val count = (map.remove(key) ?: 0) + delta
        if (count > 0) map[key] = count
        while (map.size > MAX_WORD_HISTORY_PAIRS) {
            map.remove(map.keys.first())
        }
        prefs(context).edit().putString(KEY_WORD_HISTORY, serializeCounts(map)).apply()
        KrustBridge.safeRecordWordHistory(p, w, delta)
    }

    private fun serializeCounts(map: Map<String, Int>): String =
        map.entries.joinToString(ENTRY_SEP) { "${it.key}$SEP${it.value}" }

    /** How many times each word was committed, summed over the words that preceded it. */
    @Synchronized
    fun getWordHistoryUses(context: Context): Map<String, Int> {
        val uses = HashMap<String, Int>()
        for ((key, count) in wordHistory(context)) {
            val word = key.substringAfterLast(SEP)
            uses[word] = (uses[word] ?: 0) + count
        }
        return uses
    }

    /**
     * Forgets [words] as learned words and from every history pair, as previous word too.
     * The engine keeps them until the next [KiboDictionaryLoader.reloadAllAsync].
     */
    @Synchronized
    fun forgetLearnedWords(context: Context, words: Collection<String>) {
        val doomed = words.mapTo(HashSet()) { it.trim().lowercase() }
        val learned = LinkedHashMap(getLearnedWords(context))
        learned.keys.removeAll(doomed)
        val history = wordHistory(context)
        history.keys.removeAll { key -> parseHistoryKey(key).let { it.prev in doomed || it.word in doomed } }
        prefs(context).edit()
            .putString(KEY_LEARNED_WORDS, serializeLearnedWords(learned))
            .putString(KEY_WORD_HISTORY, serializeCounts(history))
            .apply()
    }

    /** Lowercase words removed from suggestions, oldest first. */
    fun getBlockedWords(context: Context): Set<String> =
        prefs(context).getString(KEY_BLOCKED_WORDS, null)
            ?.split('\n')
            ?.filterTo(LinkedHashSet()) { it.isNotEmpty() }
            ?: emptySet()

    @Synchronized
    fun setBlockedWords(context: Context, words: Collection<String>) {
        prefs(context).edit().putString(KEY_BLOCKED_WORDS, words.joinToString("\n")).apply()
        KrustBridge.safeSetBlockedWords(words)
    }

    /** Learned words the user said are spelled as meant, though one slip from a dictionary word. */
    fun getKeptWords(context: Context): Set<String> =
        prefs(context).getString(KEY_KEPT_WORDS, null)
            ?.split('\n')
            ?.filterTo(LinkedHashSet()) { it.isNotEmpty() }
            ?: emptySet()

    @Synchronized
    fun addKeptWord(context: Context, word: String) {
        val kept = getKeptWords(context) + word.trim().lowercase()
        prefs(context).edit().putString(KEY_KEPT_WORDS, kept.joinToString("\n")).apply()
    }

    @Synchronized
    fun clearLearnedWords(context: Context) {
        wordHistory(context).clear()
        prefs(context).edit().remove(KEY_LEARNED_WORDS).remove(KEY_WORD_HISTORY).apply()
    }

    data class ClipboardEntry(
        val id: Long,
        val text: String,
        val imageFileName: String? = null,
        val imageFingerprint: String? = null,
        val pinned: Boolean,
        val createdAtMs: Long
    ) {
        val isImage: Boolean get() = !imageFileName.isNullOrEmpty()
        val dedupeKey: String get() = if (isImage) "IMG:${imageFingerprint ?: imageFileName}" else "TXT:$text"
    }

    data class ToolbarTool(
        val id: String,
        val cmd: Int,
        val title: String,
        val iconRes: Int = 0,
        val textLabel: String? = null,
        val repeater: Boolean = false
    )

    data class ToolbarItemConfig(
        val tool: ToolbarTool,
        var enabled: Boolean
    )

    val EMOJI_TOOL = ToolbarTool("emoji", KeyboardView.CMD_EMOJI_PANEL, "Emoji", R.drawable.ic_key_emoji)

    val ALL_TOOLBAR_TOOLS: List<ToolbarTool> = listOf(
        EMOJI_TOOL,
        ToolbarTool("clipboard", KeyboardView.CMD_CLIPBOARD_PANEL, "Clipboard history", R.drawable.ic_tb_clipboard),
        ToolbarTool("one_handed", KeyboardView.CMD_ONE_HANDED, "One-handed mode", R.drawable.ic_tb_one_handed),
        ToolbarTool("undo", KiboImeService.CMD_UNDO, "Undo", R.drawable.ic_tb_undo),
        ToolbarTool("redo", KiboImeService.CMD_REDO, "Redo", R.drawable.ic_tb_redo),
        ToolbarTool("cursor_left", KiboImeService.CMD_CURSOR_LEFT, "Move cursor left", R.drawable.ic_tb_left, repeater = true),
        ToolbarTool("cursor_right", KiboImeService.CMD_CURSOR_RIGHT, "Move cursor right", R.drawable.ic_tb_right, repeater = true),
        ToolbarTool("select_mode", KiboImeService.CMD_TOGGLE_SELECT, "Selection anchor mode", R.drawable.ic_tb_select_mode),
        ToolbarTool("select_word", KiboImeService.CMD_SELECT_WORD, "Select current word", R.drawable.ic_tb_select_word),
        ToolbarTool("select_all", KiboImeService.CMD_SELECT_ALL, "Select all", R.drawable.ic_tb_select_all),
        ToolbarTool("cut", KiboImeService.CMD_CUT, "Cut", R.drawable.ic_tb_cut),
        ToolbarTool("copy", KiboImeService.CMD_COPY, "Copy", R.drawable.ic_tb_copy),
        ToolbarTool("paste", KiboImeService.CMD_PASTE, "Paste", R.drawable.ic_tb_paste),
        ToolbarTool("forward_delete", KiboImeService.CMD_FORWARD_DELETE, "Forward delete", textLabel = "del", repeater = true),
        ToolbarTool("word_left", KiboImeService.CMD_WORD_LEFT, "Previous word", R.drawable.ic_tb_word_left),
        ToolbarTool("word_right", KiboImeService.CMD_WORD_RIGHT, "Next word", R.drawable.ic_tb_word_right),
        ToolbarTool("line_start", KiboImeService.CMD_LINE_START, "Start of line", R.drawable.ic_tb_line_start),
        ToolbarTool("line_end", KiboImeService.CMD_LINE_END, "End of line", R.drawable.ic_tb_line_end),
        ToolbarTool("settings", KiboImeService.CMD_OPEN_SETTINGS, "Kibo settings", R.drawable.ic_tb_settings)
    )

    private val TOOL_BY_ID: Map<String, ToolbarTool> = ALL_TOOLBAR_TOOLS.associateBy { it.id }
    private var idSeed = System.nanoTime()

    @Synchronized
    private fun nextClipboardId(): Long {
        idSeed += 1L
        return idSeed
    }

    private fun prefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** SharedPreferences keeps listeners weakly: the caller must hold [listener] while registered. */
    fun registerChangeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(context).registerOnSharedPreferenceChangeListener(listener)

    fun unregisterChangeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener)

    private const val SETTINGS_FILE_FORMAT = "kibo-settings"

    /**
     * Settings carried by export/import, with the type they are stored as ('b'oolean, 'i'nt,
     * 's'tring). Learned words, dictionaries, shortcuts and clipboard are user data and stay out.
     * Import checks each value against this type, since a mismatch would make the getter throw.
     */
    private fun portableSettings(): Map<String, Char> = mapOf(
        KEY_APPEARANCE_LOCKED to 'b', KEY_TOOLBAR_LOCKED to 'b', KEY_CLIPBOARD_LOCKED to 'b',
        KEY_LAYOUT_LOCKED to 'b', KEY_TYPING_LOCKED to 'b', KEY_GLIDE_LOCKED to 'b', KEY_FEEDBACK_LOCKED to 'b',
        KEY_THEME_MODE to 'i', KEY_KEY_BORDERS to 'b', KEY_KEY_PREVIEW to 'b',
        KEY_TOOLBAR_ENABLED to 'b', KEY_TOOLBAR_MULTI_ROW to 'b', KEY_TOOLBAR_SHARED_ROW to 'b', KEY_TOOLBAR_ITEMS to 's',
        KEY_AUTO_CAPS to 'b', KEY_NUMBER_ROW to 'b', KEY_SYMBOLS_NUMBER_ROW to 'b',
        KEY_KEY_HEIGHT_DP to 'i', KEY_SPLIT_LANDSCAPE to 'b',
        KEY_BACKSPACE_CHAR_SPEED_MS to 'i', KEY_BACKSPACE_BY_WORD to 'b', KEY_BACKSPACE_WORD_SPEED_MS to 'i',
        KEY_LONG_PRESS_DELAY_MS to 'i', KEY_NUMPAD_LONG_PRESS_MS to 'i',
        KEY_HAPTIC_ENABLED to 'b', KEY_HAPTIC_MUTE_DND to 'b', KEY_HAPTIC_MUTE_VIBRATE to 'b',
        KEY_HAPTIC_MUTE_SILENT to 'b',
        KEY_CUSTOM_SYM1_CHARS to 's', KEY_CUSTOM_SYM2_CHARS to 's', KEY_CUSTOM_LETTER_CHARS to 's',
        KEY_CLIPBOARD_MAX_ITEMS to 'i', KEY_CLIPBOARD_TTL_MINUTES to 'i', KEY_CLIPBOARD_PINNED_TTL_MINUTES to 'i',
        KEY_KEY_SOUND to 'b', KEY_SUGGESTIONS_ENABLED to 'b', KEY_AUTO_CORRECT_ENABLED to 'b',
        KEY_DOUBLE_SPACE_PERIOD to 'b', KEY_BASE_DICT_ENABLED to 'b',
        KEY_SUGGESTION_HIGHLIGHT_MODE to 'i', KEY_SUGGESTION_ACCENT_COLOR to 'i',
        KEY_GLIDE_RECORDING to 'b', KEY_GLIDE_CALIBRATION to 's', KEY_GLIDE_CALIBRATION_RESULT to 's',
        KEY_GLIDE_AUTO_TUNE to 'b', KEY_RECENT_COLORS to 's',
        KEY_GLIDE_TYPING_ENABLED to 'b', KEY_GLIDE_TRAIL_ENABLED to 'b',
        KEY_GLIDE_TRAIL_STYLE to 'i', KEY_GLIDE_TRAIL_COLOR to 'i',
        KEY_KEY_HINTS to 'b', KEY_SWIPE_UP_ALTERNATE to 'b', KEY_SWIPE_UP_PREVIEW to 'b', KEY_SWIPE_UP_CHOICES to 's', KEY_ANIMATIONS to 'b', KEY_ONE_HANDED to 'b', KEY_ONE_HANDED_RIGHT to 'b', KEY_EMOJI_KEY_PLACEMENT to 'i',
        KEY_EMOJI_TAB_COLOR to 'i', KEY_EMOJI_ABC_COLOR to 'i', KEY_EMOJI_DEFAULT_TONE to 'i', KEY_EMOJI_SUGGESTIONS to 'b', KEY_AUTO_PAIRS to 's',
        KEY_UNDO_AUTOCORRECT to 'b', KEY_CORRECT_BEFORE_GLIDE to 'b', KEY_SPLIT_WORDS to 'b',
        KEY_SETTINGS_AMOLED to 'b'
    ) + SUPPORTED_LANGUAGES.associate { letterRowsKey(it) to 's' } + listOf(
        KEY_CORNER_RADIUS_DP, KEY_GAP_DP, KEY_LABEL_SCALE_PCT,
        KEYBOARD_BOTTOM_PAD_DP, GLIDE_TRAIL_WIDTH_PCT, KEY_SOUND_VOLUME_PCT, ONE_HANDED_WIDTH_PCT
    ).plus(ROW_HEIGHT_PCT).associate { it.key to 'i' }

    /**
     * Every setting the user changed, as JSON; untouched ones keep following future defaults.
     * Personal words and imported dictionaries ride along only when asked for.
     */
    fun exportSettings(context: Context, includePersonalWords: Boolean, includeDictionaries: Boolean): String {
        migrateLegacyLetters(context)
        val stored = prefs(context).all
        val values = JSONObject()
        for (key in portableSettings().keys) {
            stored[key]?.let { values.put(key, it) }
        }
        val root = JSONObject()
            .put("format", SETTINGS_FILE_FORMAT)
            .put("version", 2)
            .put("values", values)
        if (includePersonalWords) {
            root.put("personalWords", JSONArray().apply {
                for (p in getPersonalWords(context)) {
                    put(JSONObject()
                        .put("word", p.word)
                        .put("languages", p.languages.joinToString(","))
                        .put("shortcut", p.shortcut))
                }
            })
        }
        if (includeDictionaries) {
            val dir = getDictionariesDir(context)
            root.put("dictionaries", JSONArray().apply {
                for (d in getImportedDictionaries(context)) {
                    val bytes = try {
                        File(dir, d.fileName).readBytes()
                    } catch (_: Exception) {
                        continue
                    }
                    put(JSONObject()
                        .put("name", d.displayName)
                        .put("languages", d.languages.joinToString(","))
                        .put("enabled", d.enabled)
                        .put("data", Base64.getEncoder().encodeToString(bytes)))
                }
            })
        }
        return root.toString(2)
    }

    data class ImportResult(val settings: Int, val personalWords: Int, val dictionaries: Int)

    /**
     * Applies a file from [exportSettings], or returns null if it is not one. Settings the file
     * leaves out were at their default when exported, so they are reset too; personal words and
     * dictionaries are added to the ones already here.
     */
    fun importSettings(context: Context, json: String): ImportResult? {
        val root = parseRoot(json) ?: return null
        val parsed = parseValues(root.getJSONObject("values"))
        val editor = prefs(context).edit()
        for ((key, value) in parsed) {
            when (value) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.apply()
        val words = parsePersonalWords(root)
        if (words.isNotEmpty()) mergePersonalWords(context, words)
        return ImportResult(parsed.values.count { it != null }, words.size, importBackupDictionaries(context, root))
    }

    private fun parseRoot(json: String): JSONObject? {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return null
        }
        return root.takeIf { it.optString("format") == SETTINGS_FILE_FORMAT && it.optJSONObject("values") != null }
    }

    /**
     * What [importSettings] would write: a value per setting in the file, null for each one it
     * leaves out (reset), and no entry for a wrongly typed value, which keeps the current one.
     */
    internal fun parseSettings(json: String): Map<String, Any?>? =
        parseRoot(json)?.let { parseValues(it.getJSONObject("values")) }

    private fun parseValues(values: JSONObject): Map<String, Any?> {
        val parsed = HashMap<String, Any?>()
        for ((key, type) in portableSettings()) {
            val value = values.opt(key)
            if (value == null) {
                parsed[key] = null
                continue
            }
            parsed[key] = when (type) {
                'b' -> value as? Boolean
                'i' -> (value as? Number)?.takeIf { it.toDouble() == it.toInt().toDouble() }?.toInt()
                else -> value as? String
            } ?: continue
        }
        return parsed
    }

    internal fun parsePersonalWords(json: String): List<PersonalWordEntry> =
        parseRoot(json)?.let(::parsePersonalWords).orEmpty()

    private fun parsePersonalWords(root: JSONObject): List<PersonalWordEntry> {
        val array = root.optJSONArray("personalWords") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val word = cleanEntryField(obj.optString("word"))
            if (word.isEmpty()) return@mapNotNull null
            PersonalWordEntry(
                id = "",
                word = word,
                languages = parseLanguagesSet(obj.optString("languages")),
                shortcut = cleanEntryField(obj.optString("shortcut"))
            )
        }
    }

    @Synchronized
    private fun mergePersonalWords(context: Context, incoming: List<PersonalWordEntry>) {
        val current = getPersonalWords(context)
        // Inserted at the top one by one, so walk backwards to keep the exported order.
        for (entry in incoming.asReversed()) {
            current.removeAll { it.word.equals(entry.word, ignoreCase = true) }
            current.add(0, entry.copy(id = nextClipboardId().toString()))
        }
        savePersonalWords(context, current)
    }

    /** A dictionary whose name is already imported is skipped, so importing twice adds nothing. */
    private fun importBackupDictionaries(context: Context, root: JSONObject): Int {
        val array = root.optJSONArray("dictionaries") ?: return 0
        val existing = getImportedDictionaries(context).mapTo(HashSet()) { it.displayName }
        var imported = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            if (name.isBlank() || !existing.add(name)) continue
            val bytes = try {
                Base64.getDecoder().decode(obj.optString("data"))
            } catch (_: IllegalArgumentException) {
                continue
            }
            val dict = importDictionaryBytes(context, bytes, name, parseLanguagesSet(obj.optString("languages")))
                ?: continue
            if (!obj.optBoolean("enabled", true)) toggleImportedDictionary(context, dict.id)
            imported++
        }
        return imported
    }

    fun isGroupLocked(context: Context, group: SettingsGroup): Boolean =
        prefs(context).getBoolean(group.lockKey, false)

    fun setGroupLocked(context: Context, group: SettingsGroup, locked: Boolean) {
        prefs(context).edit().putBoolean(group.lockKey, locked).apply()
    }

    fun getThemeMode(context: Context): Int =
        prefs(context).getInt(KEY_THEME_MODE, THEME_DYNAMIC)
            .coerceIn(THEME_DARK, THEME_DYNAMIC)

    fun setThemeMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_THEME_MODE, mode.coerceIn(THEME_DARK, THEME_DYNAMIC)).apply()
    }

    fun isKeyBordersEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KEY_BORDERS, false)

    fun setKeyBordersEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEY_BORDERS, enabled).apply()
    }

    fun isKeyPreviewEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KEY_PREVIEW, true)

    fun setKeyPreviewEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEY_PREVIEW, enabled).apply()
    }

    fun isToolbarEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOOLBAR_ENABLED, true)

    fun setToolbarEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOOLBAR_ENABLED, enabled).apply()
    }

    fun isToolbarMultiRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOOLBAR_MULTI_ROW, false)

    fun setToolbarMultiRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOOLBAR_MULTI_ROW, enabled).apply()
    }

    /** The toolbar sits in the suggestion row, shown while there is nothing to suggest. */
    fun isToolbarInSuggestionRow(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TOOLBAR_SHARED_ROW, false)

    fun setToolbarInSuggestionRow(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TOOLBAR_SHARED_ROW, enabled).apply()
    }

    fun getToolbarConfig(context: Context): MutableList<ToolbarItemConfig> {
        val raw = prefs(context).getString(KEY_TOOLBAR_ITEMS, null)
        if (raw.isNullOrBlank()) {
            return ALL_TOOLBAR_TOOLS.map { ToolbarItemConfig(it, true) }.toMutableList()
        }
        val result = ArrayList<ToolbarItemConfig>(ALL_TOOLBAR_TOOLS.size)
        val seenIds = HashSet<String>(ALL_TOOLBAR_TOOLS.size)
        for (token in raw.split(',')) {
            val parts = token.split(':')
            if (parts.size != 2) continue
            val id = parts[0]
            val tool = TOOL_BY_ID[id] ?: continue
            if (seenIds.add(id)) {
                result.add(ToolbarItemConfig(tool, parts[1] == "1"))
            }
        }
        for (tool in ALL_TOOLBAR_TOOLS) {
            if (seenIds.add(tool.id)) {
                result.add(ToolbarItemConfig(tool, true))
            }
        }
        return result
    }

    fun saveToolbarConfig(context: Context, items: List<ToolbarItemConfig>) {
        val serialized = items.joinToString(",") { "${it.tool.id}:${if (it.enabled) "1" else "0"}" }
        prefs(context).edit().putString(KEY_TOOLBAR_ITEMS, serialized).apply()
    }

    fun resetToolbarConfig(context: Context): MutableList<ToolbarItemConfig> {
        resetGroup(context, SettingsGroup.TOOLBAR)
        return getToolbarConfig(context)
    }

    fun isAutoCapsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CAPS, false)

    fun setAutoCapsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CAPS, enabled).apply()
        syncToRust(context)
    }

    fun isNumberRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NUMBER_ROW, false)

    fun setNumberRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NUMBER_ROW, enabled).apply()
    }

    fun isSymbolsNumberRowEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SYMBOLS_NUMBER_ROW, true)

    fun setSymbolsNumberRowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYMBOLS_NUMBER_ROW, enabled).apply()
    }

    fun getKeyHeightDp(context: Context): Int =
        prefs(context).getInt(KEY_KEY_HEIGHT_DP, DEFAULT_KEY_HEIGHT_DP)
            .coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP)

    fun setKeyHeightDp(context: Context, heightDp: Int) {
        val clamped = heightDp.coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP)
        prefs(context).edit().putInt(KEY_KEY_HEIGHT_DP, clamped).apply()
    }

    fun isSplitLandscapeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPLIT_LANDSCAPE, true)

    fun setSplitLandscapeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPLIT_LANDSCAPE, enabled).apply()
    }

    fun getBackspaceCharSpeedMs(context: Context): Int =
        prefs(context).getInt(KEY_BACKSPACE_CHAR_SPEED_MS, DEFAULT_CHAR_DELETE_MS)
            .coerceIn(MIN_CHAR_DELETE_MS, MAX_CHAR_DELETE_MS)

    fun setBackspaceCharSpeedMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_CHAR_DELETE_MS, MAX_CHAR_DELETE_MS)
        prefs(context).edit().putInt(KEY_BACKSPACE_CHAR_SPEED_MS, clamped).apply()
    }

    fun isBackspaceByWordEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BACKSPACE_BY_WORD, false)

    fun setBackspaceByWordEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BACKSPACE_BY_WORD, enabled).apply()
        syncToRust(context)
    }

    fun getBackspaceWordSpeedMs(context: Context): Int =
        prefs(context).getInt(KEY_BACKSPACE_WORD_SPEED_MS, DEFAULT_WORD_DELETE_MS)
            .coerceIn(MIN_WORD_DELETE_MS, MAX_WORD_DELETE_MS)

    fun setBackspaceWordSpeedMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_WORD_DELETE_MS, MAX_WORD_DELETE_MS)
        prefs(context).edit().putInt(KEY_BACKSPACE_WORD_SPEED_MS, clamped).apply()
    }

    fun getLongPressDelayMs(context: Context): Int =
        prefs(context).getInt(KEY_LONG_PRESS_DELAY_MS, DEFAULT_LONG_PRESS_MS)
            .coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS)

    fun setLongPressDelayMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS)
        prefs(context).edit().putInt(KEY_LONG_PRESS_DELAY_MS, clamped).apply()
    }

    fun getNumpadLongPressMs(context: Context): Int =
        prefs(context).getInt(KEY_NUMPAD_LONG_PRESS_MS, DEFAULT_NUMPAD_LONG_PRESS_MS)
            .coerceIn(MIN_NUMPAD_LONG_PRESS_MS, MAX_NUMPAD_LONG_PRESS_MS)

    fun setNumpadLongPressMs(context: Context, ms: Int) {
        val clamped = ms.coerceIn(MIN_NUMPAD_LONG_PRESS_MS, MAX_NUMPAD_LONG_PRESS_MS)
        prefs(context).edit().putInt(KEY_NUMPAD_LONG_PRESS_MS, clamped).apply()
    }

    fun isHapticEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_ENABLED, true)

    fun setHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_ENABLED, enabled).apply()
    }

    fun isHapticMuteDndEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_MUTE_DND, true)

    fun setHapticMuteDndEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_MUTE_DND, enabled).apply()
    }

    fun isHapticMuteVibrateEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_MUTE_VIBRATE, false)

    fun setHapticMuteVibrateEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_MUTE_VIBRATE, enabled).apply()
    }

    fun isHapticMuteSilentEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC_MUTE_SILENT, true)

    fun setHapticMuteSilentEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC_MUTE_SILENT, enabled).apply()
    }

    // --- Custom Key Layout with Automatic Swap ---

    fun getCustomSym1Chars(context: Context): String {
        val raw = prefs(context).getString(KEY_CUSTOM_SYM1_CHARS, null) ?: return DEFAULT_SYM1_CHARS
        if (raw.length == DEFAULT_SYM1_CHARS.length) return raw
        if (raw == "@#€_&-+()*\"':;!?,. ") {
            prefs(context).edit().putString(KEY_CUSTOM_SYM1_CHARS, DEFAULT_SYM1_CHARS).apply()
        }
        return DEFAULT_SYM1_CHARS
    }

    fun getCustomSym2Chars(context: Context): String {
        val raw = prefs(context).getString(KEY_CUSTOM_SYM2_CHARS, null) ?: return DEFAULT_SYM2_CHARS
        if (raw.length == DEFAULT_SYM2_CHARS.length) return raw
        if (raw == "~`|•√π÷×§Δ£¢¥^°={}\\%©®™✓[]<>") {
            prefs(context).edit().putString(KEY_CUSTOM_SYM2_CHARS, DEFAULT_SYM2_CHARS).apply()
        }
        return DEFAULT_SYM2_CHARS
    }

    private fun letterRowsKey(lang: String) = "letter_rows_$lang"

    /** The letter rows the keyboard shows for [lang]. */
    fun getLetterRows(context: Context, lang: String): List<String> {
        migrateLegacyLetters(context)
        return KeyboardLayouts.decodeRows(prefs(context).getString(letterRowsKey(lang), null))
            ?: KeyboardLayouts.defaultLetterRows(lang)
    }

    /**
     * Before layouts were per language, one 26-letter order applied everywhere: it becomes the
     * layout of every 26-letter language, so it keeps working and travels with exports.
     */
    private fun migrateLegacyLetters(context: Context) {
        val sp = prefs(context)
        val legacy = sp.getString(KEY_CUSTOM_LETTER_CHARS, null) ?: return
        val editor = sp.edit().remove(KEY_CUSTOM_LETTER_CHARS)
        if (legacy.length == 26) {
            val qwerty = KeyboardLayouts.defaultLetterRows("EN")
            val rows = listOf(legacy.substring(0, 10), legacy.substring(10, 19), legacy.substring(19))
            KeyboardLayouts.decodeRows(KeyboardLayouts.encodeRows(rows))?.let { valid ->
                for (lang in SUPPORTED_LANGUAGES) {
                    // The old single layout was edited from QWERTY, so only QWERTY languages inherit it.
                    if (KeyboardLayouts.defaultLetterRows(lang) == qwerty && !sp.contains(letterRowsKey(lang))) {
                        editor.putString(letterRowsKey(lang), KeyboardLayouts.encodeRows(valid))
                    }
                }
            }
        }
        editor.apply()
    }

    fun copyLetterRows(context: Context, from: String, to: Collection<String>) {
        val encoded = KeyboardLayouts.encodeRows(getLetterRows(context, from))
        prefs(context).edit().apply { to.forEach { putString(letterRowsKey(it), encoded) } }.apply()
    }

    fun assignSymbolWithSwap(context: Context, page: Int, slotIndex: Int, newChar: Char) {
        val s1 = getCustomSym1Chars(context).toCharArray()
        val s2 = getCustomSym2Chars(context).toCharArray()
        val targetArr = if (page == 1) s1 else s2
        if (slotIndex !in targetArr.indices) return
        val oldChar = targetArr[slotIndex]
        if (oldChar == newChar) return

        val idxInS1 = s1.indexOf(newChar)
        val idxInS2 = s2.indexOf(newChar)
        if (idxInS1 != -1) {
            s1[idxInS1] = oldChar
        } else if (idxInS2 != -1) {
            s2[idxInS2] = oldChar
        }
        targetArr[slotIndex] = newChar

        prefs(context).edit()
            .putString(KEY_CUSTOM_SYM1_CHARS, String(s1))
            .putString(KEY_CUSTOM_SYM2_CHARS, String(s2))
            .apply()
    }

    fun assignLetterWithSwap(context: Context, lang: String, slotIndex: Int, newChar: Char) {
        val rows = KeyboardLayouts.swapLetter(getLetterRows(context, lang), slotIndex, newChar)
        prefs(context).edit().putString(letterRowsKey(lang), KeyboardLayouts.encodeRows(rows)).apply()
    }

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

    private fun groupKeys(group: SettingsGroup): List<String> = when (group) {
        SettingsGroup.APPEARANCE -> listOf(KEY_THEME_MODE, KEY_SETTINGS_AMOLED, KEY_KEY_BORDERS, KEY_KEY_PREVIEW, KEY_KEY_HINTS, KEY_SWIPE_UP_ALTERNATE, KEY_SWIPE_UP_PREVIEW,
            KEY_SWIPE_UP_CHOICES, KEY_ANIMATIONS) +
            listOf(KEY_CORNER_RADIUS_DP, KEY_GAP_DP, KEY_LABEL_SCALE_PCT, GLIDE_TRAIL_WIDTH_PCT).map { it.key }
        SettingsGroup.LAYOUT -> listOf(
            KEY_NUMBER_ROW, KEY_SYMBOLS_NUMBER_ROW, KEY_SPLIT_LANDSCAPE, KEY_KEY_HEIGHT_DP,
            KEY_CUSTOM_SYM1_CHARS, KEY_CUSTOM_SYM2_CHARS, KEY_CUSTOM_LETTER_CHARS, KEYBOARD_BOTTOM_PAD_DP.key,
            KEY_ONE_HANDED, KEY_ONE_HANDED_RIGHT, ONE_HANDED_WIDTH_PCT.key, KEY_EMOJI_KEY_PLACEMENT,
            KEY_EMOJI_TAB_COLOR, KEY_EMOJI_ABC_COLOR, KEY_EMOJI_DEFAULT_TONE
        ) + ROW_HEIGHT_PCT.map { it.key } + SUPPORTED_LANGUAGES.map(::letterRowsKey)
        SettingsGroup.CLIPBOARD -> listOf(KEY_CLIPBOARD_MAX_ITEMS, KEY_CLIPBOARD_TTL_MINUTES, KEY_CLIPBOARD_PINNED_TTL_MINUTES)
        SettingsGroup.TOOLBAR -> listOf(KEY_TOOLBAR_ITEMS)
        // Dictionary choice and glide recording are left alone: resetting them would reload or drop data.
        SettingsGroup.TYPING -> listOf(
            KEY_AUTO_CAPS, KEY_AUTO_CORRECT_ENABLED, KEY_UNDO_AUTOCORRECT, KEY_CORRECT_BEFORE_GLIDE, KEY_SPLIT_WORDS,
            KEY_EMOJI_SUGGESTIONS, KEY_SUGGESTIONS_ENABLED, KEY_DOUBLE_SPACE_PERIOD,
            KEY_SUGGESTION_HIGHLIGHT_MODE, KEY_SUGGESTION_ACCENT_COLOR, KEY_AUTO_PAIRS
        )
        SettingsGroup.GLIDE -> listOf(
            KEY_GLIDE_TYPING_ENABLED, KEY_GLIDE_TRAIL_ENABLED, KEY_GLIDE_TRAIL_STYLE, KEY_GLIDE_TRAIL_COLOR,
            KEY_GLIDE_CALIBRATION, KEY_GLIDE_CALIBRATION_RESULT, KEY_GLIDE_AUTO_TUNE,
            KEY_GLIDE_TUNED_AT, KEY_GLIDE_TUNED_AUTO, KEY_GLIDE_MISREAD_WORDS
        )
        SettingsGroup.FEEDBACK -> listOf(
            KEY_BACKSPACE_CHAR_SPEED_MS, KEY_BACKSPACE_BY_WORD, KEY_BACKSPACE_WORD_SPEED_MS,
            KEY_LONG_PRESS_DELAY_MS, KEY_NUMPAD_LONG_PRESS_MS,
            KEY_HAPTIC_ENABLED, KEY_HAPTIC_MUTE_DND, KEY_HAPTIC_MUTE_VIBRATE, KEY_HAPTIC_MUTE_SILENT,
            KEY_KEY_SOUND, KEY_SOUND_VOLUME_PCT.key
        )
    }

    fun resetGroup(context: Context, group: SettingsGroup) {
        prefs(context).edit().apply { groupKeys(group).forEach(::remove) }.apply()
    }

    fun resetCustomLayouts(context: Context) {
        prefs(context).edit()
            .remove(KEY_CUSTOM_SYM1_CHARS)
            .remove(KEY_CUSTOM_SYM2_CHARS)
            .remove(KEY_CUSTOM_LETTER_CHARS)
            .apply { SUPPORTED_LANGUAGES.forEach { remove(letterRowsKey(it)) } }
            .apply()
    }

    // --- Clipboard History (Text + Auto-Captured Screenshots), Anti-Resurrection & Auto-Expiry ---

    val screenshotReadPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasScreenshotReadPermission(context: Context): Boolean =
        context.checkSelfPermission(screenshotReadPermission) == PackageManager.PERMISSION_GRANTED

    fun getClipboardMaxItems(context: Context): Int =
        prefs(context).getInt(KEY_CLIPBOARD_MAX_ITEMS, DEFAULT_CLIPBOARD_ITEMS)
            .coerceIn(MIN_CLIPBOARD_ITEMS, MAX_CLIPBOARD_ITEMS)

    fun setClipboardMaxItems(context: Context, maxItems: Int) {
        val clamped = maxItems.coerceIn(MIN_CLIPBOARD_ITEMS, MAX_CLIPBOARD_ITEMS)
        prefs(context).edit().putInt(KEY_CLIPBOARD_MAX_ITEMS, clamped).apply()
        getClipboardEntries(context)
    }

    fun getClipboardTtlMinutes(context: Context): Int =
        prefs(context).getInt(KEY_CLIPBOARD_TTL_MINUTES, DEFAULT_CLIPBOARD_TTL_MIN)
            .coerceIn(MIN_CLIPBOARD_TTL_MIN, MAX_CLIPBOARD_TTL_MIN)

    fun setClipboardTtlMinutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(MIN_CLIPBOARD_TTL_MIN, MAX_CLIPBOARD_TTL_MIN)
        prefs(context).edit().putInt(KEY_CLIPBOARD_TTL_MINUTES, clamped).apply()
        getClipboardEntries(context)
    }

    fun isClipboardTtlKey(key: String?): Boolean =
        key == KEY_CLIPBOARD_TTL_MINUTES || key == KEY_CLIPBOARD_PINNED_TTL_MINUTES

    fun getClipboardPinnedTtlMinutes(context: Context): Int =
        prefs(context).getInt(KEY_CLIPBOARD_PINNED_TTL_MINUTES, DEFAULT_CLIPBOARD_PINNED_TTL_MIN)
            .coerceIn(MIN_CLIPBOARD_PINNED_TTL_MIN, MAX_CLIPBOARD_PINNED_TTL_MIN)

    fun setClipboardPinnedTtlMinutes(context: Context, minutes: Int) {
        val clamped = minutes.coerceIn(MIN_CLIPBOARD_PINNED_TTL_MIN, MAX_CLIPBOARD_PINNED_TTL_MIN)
        prefs(context).edit().putInt(KEY_CLIPBOARD_PINNED_TTL_MINUTES, clamped).apply()
        getClipboardEntries(context)
    }

    private fun getDeletedKeys(sp: SharedPreferences): MutableSet<String> {
        val raw = sp.getString(KEY_DELETED_CLIP_KEYS, null) ?: return LinkedHashSet()
        return raw.split(ENTRY_SEP).filterTo(LinkedHashSet()) { it.isNotEmpty() }
    }

    private fun markKeysAsDeleted(sp: SharedPreferences, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val existing = getDeletedKeys(sp)
        existing.removeAll(keys.toSet())
        existing.addAll(keys)
        val trimmed = existing.toList().takeLast(60)
        sp.edit()
            .putString(KEY_DELETED_CLIP_KEYS, trimmed.joinToString(ENTRY_SEP))
            .putLong(KEY_LAST_DELETED_AT_MS, System.currentTimeMillis())
            .apply()
    }

    private fun unmarkKeyDeleted(sp: SharedPreferences, key: String) {
        val existing = getDeletedKeys(sp)
        if (existing.remove(key)) {
            sp.edit().putString(KEY_DELETED_CLIP_KEYS, existing.joinToString(ENTRY_SEP)).apply()
        }
    }

    private fun isBlockedByDeletion(sp: SharedPreferences, key: String, sourceTimestampMs: Long): Boolean {
        val deletedKeys = getDeletedKeys(sp)
        if (key !in deletedKeys) return false
        val lastDeletedAt = sp.getLong(KEY_LAST_DELETED_AT_MS, 0L)
        // If the system clip timestamp is unknown (0) or older/equal to when the user deleted it, block resurrection
        return sourceTimestampMs <= 0L || sourceTimestampMs <= lastDeletedAt
    }

    @Synchronized
    fun getClipboardEntries(context: Context): MutableList<ClipboardEntry> {
        val sp = prefs(context)
        if (sp.contains("clipboard_history_v2") || sp.contains("clipboard_history_v3")) {
            sp.edit()
                .remove("clipboard_history_v2")
                .remove("clipboard_history_v3")
                .apply()
        }

        val raw = sp.getString(KEY_CLIPBOARD_HISTORY, null)
        if (raw.isNullOrEmpty()) {
            pruneOrphanPrivateCopies(context, emptyList())
            return mutableListOf()
        }

        val imagesDir = KiboClipboardProvider.getImagesDir(context)
        val parsed = ArrayList<ClipboardEntry>()
        var dirty = false

        for (chunk in raw.split(ENTRY_SEP)) {
            val parts = chunk.split(SEP, limit = 6)
            if (parts.size != 6) {
                dirty = true
                continue
            }
            val id = parts[0].toLongOrNull()
            val pinned = parts[1] == "1"
            val createdAt = parts[2].toLongOrNull()
            val kind = parts[3]
            val meta = parts[4]
            val payload = parts[5]

            if (id == null || createdAt == null) {
                dirty = true
                continue
            }

            if (kind == "I") {
                val imgFile = File(imagesDir, payload)
                if (payload.isEmpty() || !imgFile.exists()) {
                    dirty = true
                    continue
                }
                parsed.add(
                    ClipboardEntry(
                        id = id,
                        text = "",
                        imageFileName = payload,
                        imageFingerprint = meta.ifEmpty { payload },
                        pinned = pinned,
                        createdAtMs = createdAt
                    )
                )
            } else {
                if (payload.isEmpty()) {
                    dirty = true
                    continue
                }
                parsed.add(
                    ClipboardEntry(
                        id = id,
                        text = payload,
                        pinned = pinned,
                        createdAtMs = createdAt
                    )
                )
            }
        }

        val normalized = normalizeAndPurge(context, parsed)
        if (dirty || normalized.size != parsed.size) {
            persistClipboardEntries(context, sp, normalized)
        }
        return normalized
    }

    private fun normalizeAndPurge(
        context: Context,
        entries: List<ClipboardEntry>
    ): MutableList<ClipboardEntry> {
        val now = System.currentTimeMillis()
        val unpinnedTtlMs = getClipboardTtlMinutes(context) * 60_000L
        val pinnedTtlMs = getClipboardPinnedTtlMinutes(context) * 60_000L
        val maxItems = getClipboardMaxItems(context)

        val valid = entries.filter { entry ->
            val maxAgeMs = if (entry.pinned) pinnedTtlMs else unpinnedTtlMs
            (now - entry.createdAtMs) < maxAgeMs
        }

        val dedupedMap = LinkedHashMap<String, ClipboardEntry>(valid.size)
        for (item in valid) {
            val key = item.dedupeKey
            val existing = dedupedMap[key]
            if (existing == null) {
                dedupedMap[key] = item
            } else if (item.pinned && !existing.pinned) {
                dedupedMap[key] = item
            }
        }

        val pinned = ArrayList<ClipboardEntry>()
        val unpinned = ArrayList<ClipboardEntry>()
        for (item in dedupedMap.values) {
            if (item.pinned) pinned.add(item) else unpinned.add(item)
        }

        val merged = ArrayList<ClipboardEntry>(maxItems)
        for (p in pinned) {
            if (merged.size >= maxItems) break
            merged.add(p)
        }
        for (u in unpinned) {
            if (merged.size >= maxItems) break
            merged.add(u)
        }
        return merged
    }

    /**
     * An entry's timer runs from the copy, not from when Kibo saw it: the system clip is synced
     * again at every keyboard opening, and must not come back with its time reset.
     */
    private fun copiedAt(sourceTimestampMs: Long): Long {
        val now = System.currentTimeMillis()
        return if (sourceTimestampMs in 1..now) sourceTimestampMs else now
    }

    /** When the first of [entries] runs out of time, or null if there are none. */
    fun clipboardExpiryAt(context: Context, entries: List<ClipboardEntry>): Long? {
        val unpinnedTtlMs = getClipboardTtlMinutes(context) * 60_000L
        val pinnedTtlMs = getClipboardPinnedTtlMinutes(context) * 60_000L
        return entries.minOfOrNull { it.createdAtMs + if (it.pinned) pinnedTtlMs else unpinnedTtlMs }
    }

    private fun persistClipboardEntries(
        context: Context,
        sp: SharedPreferences,
        entries: List<ClipboardEntry>
    ) {
        if (entries.isEmpty()) {
            sp.edit().remove(KEY_CLIPBOARD_HISTORY).apply()
            pruneOrphanPrivateCopies(context, emptyList())
            return
        }
        val serialized = entries.joinToString(ENTRY_SEP) { entry ->
            val kind = if (entry.isImage) "I" else "T"
            val meta = if (entry.isImage) (entry.imageFingerprint ?: "") else ""
            val payload = if (entry.isImage) (entry.imageFileName ?: "") else entry.text
            "${entry.id}$SEP${if (entry.pinned) "1" else "0"}$SEP${entry.createdAtMs}$SEP$kind$SEP$meta$SEP$payload"
        }
        sp.edit().putString(KEY_CLIPBOARD_HISTORY, serialized).apply()
        pruneOrphanPrivateCopies(context, entries)
    }

    // Only deletes Kibo's own private sandboxed cache files; never touches Gallery or DCIM
    private fun pruneOrphanPrivateCopies(context: Context, activeEntries: List<ClipboardEntry>) {
        val dir = KiboClipboardProvider.getImagesDir(context)
        val activeFiles = activeEntries.mapNotNullTo(HashSet()) { it.imageFileName }
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in activeFiles) {
                file.delete()
            }
        }
    }

    @Synchronized
    fun recordClipboardText(
        context: Context,
        rawText: String,
        sourceTimestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        val text = rawText.trim('\u0000')
        // History lives in the settings file, which every process start loads whole: a copied log or book
        // stays pasteable from the system clipboard only. ENTRY_SEP inside would split the entry when read back.
        if (text.isBlank() || text.length > MAX_CLIPBOARD_TEXT_CHARS || ENTRY_SEP in text) return false

        val sp = prefs(context)
        val dedupeKey = "TXT:$text"
        if (isBlockedByDeletion(sp, dedupeKey, sourceTimestampMs)) {
            return false
        }
        unmarkKeyDeleted(sp, dedupeKey)

        val copiedAt = copiedAt(sourceTimestampMs)
        val current = getClipboardEntries(context)

        val existingIdx = current.indexOfFirst { !it.isImage && it.text == text }
        if (existingIdx != -1 && copiedAt <= current[existingIdx].createdAtMs) return false

        val wasPinned = if (existingIdx != -1) current.removeAt(existingIdx).pinned else false
        current.add(
            0,
            ClipboardEntry(
                id = nextClipboardId(),
                text = text,
                pinned = wasPinned,
                createdAtMs = copiedAt
            )
        )

        val normalized = normalizeAndPurge(context, current)
        persistClipboardEntries(context, sp, normalized)
        return true
    }

    fun recordClipboardImage(
        context: Context,
        sourceUri: Uri,
        sourceTimestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        val bitmap = decodeBoundedBitmapWithRetry(context, sourceUri, 1080) ?: return false
        try {
            val fingerprint = computeBitmapFingerprint(bitmap)
            val dedupeKey = "IMG:$fingerprint"
            val copiedAt = copiedAt(sourceTimestampMs)

            synchronized(this) {
                val sp = prefs(context)
                if (isBlockedByDeletion(sp, dedupeKey, sourceTimestampMs)) {
                    return false
                }
                unmarkKeyDeleted(sp, dedupeKey)

                val current = getClipboardEntries(context)
                val existingIdx = current.indexOfFirst { it.isImage && it.imageFingerprint == fingerprint }
                if (existingIdx != -1 && copiedAt <= current[existingIdx].createdAtMs) return false

                val newId = nextClipboardId()
                val fileName = "clip_$newId.png"
                val outFile = File(KiboClipboardProvider.getImagesDir(context), fileName)
                FileOutputStream(outFile).use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)) {
                        outFile.delete()
                        return false
                    }
                }

                val wasPinned = if (existingIdx != -1) {
                    current.removeAt(existingIdx).pinned
                } else {
                    false
                }

                current.add(
                    0,
                    ClipboardEntry(
                        id = newId,
                        text = "",
                        imageFileName = fileName,
                        imageFingerprint = fingerprint,
                        pinned = wasPinned,
                        createdAtMs = copiedAt
                    )
                )

                val normalized = normalizeAndPurge(context, current)
                persistClipboardEntries(context, sp, normalized)
                return true
            }
        } catch (_: Throwable) {
            return false
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Automatically detects new screenshots added to Android's MediaStore (just like Gboard),
     * without requiring the user to tap any system "Copy" button.
     */
    fun syncRecentScreenshots(context: Context): Boolean {
        if (!hasScreenshotReadPermission(context)) return false
        return try {
            val sp = prefs(context)
            var lastSeenId = sp.getLong(KEY_LAST_SEEN_MEDIA_ID, -1L)

            // On first run, set baseline to screenshots older than 15 seconds so old history isn't imported
            if (lastSeenId < 0L) {
                val baselineCutoffSec = (System.currentTimeMillis() - 15_000L) / 1000L
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Images.Media._ID),
                    "${MediaStore.Images.Media.DATE_ADDED} < ?",
                    arrayOf(baselineCutoffSec.toString()),
                    "${MediaStore.Images.Media._ID} DESC"
                )?.use { c ->
                    lastSeenId = if (c.moveToFirst()) c.getLong(0) else 0L
                } ?: run { lastSeenId = 0L }
                sp.edit().putLong(KEY_LAST_SEEN_MEDIA_ID, lastSeenId).apply()
            }

            val recentCutoffSec = (System.currentTimeMillis() - 120_000L) / 1000L
            val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.RELATIVE_PATH,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.MediaColumns.IS_PENDING
                )
            } else {
                arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DATA,
                    MediaStore.Images.Media.DISPLAY_NAME
                )
            }

            val selection = "${MediaStore.Images.Media._ID} > ? AND ${MediaStore.Images.Media.DATE_ADDED} >= ?"
            val args = arrayOf(lastSeenId.toString(), recentCutoffSec.toString())

            var importedAny = false
            var highestCompletedId = lastSeenId

            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                "${MediaStore.Images.Media._ID} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val relPathCol = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                val dataCol = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (pendingCol != -1 && cursor.getInt(pendingCol) != 0) {
                        // Still being written by SystemUI; wait for next observer tick
                        break
                    }
                    if (id > highestCompletedId) {
                        highestCompletedId = id
                    }

                    val relPath = if (relPathCol != -1) cursor.getString(relPathCol) ?: "" else ""
                    val dataPath = if (dataCol != -1) cursor.getString(dataCol) ?: "" else ""
                    val displayName = if (nameCol != -1) cursor.getString(nameCol) ?: "" else ""

                    val isScreenshot = relPath.contains("screenshot", ignoreCase = true) ||
                            dataPath.contains("screenshot", ignoreCase = true) ||
                            displayName.startsWith("Screenshot", ignoreCase = true)

                    if (isScreenshot) {
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        if (recordClipboardImage(context, uri, System.currentTimeMillis())) {
                            importedAny = true
                        }
                    }
                }
            }

            if (highestCompletedId > lastSeenId) {
                sp.edit().putLong(KEY_LAST_SEEN_MEDIA_ID, highestCompletedId).apply()
            }
            importedAny
        } catch (_: Throwable) {
            false
        }
    }

    private fun decodeBoundedBitmapWithRetry(context: Context, uri: Uri, maxDimPx: Int): Bitmap? {
        for (attempt in 0..2) {
            val bmp = decodeBoundedBitmapOnce(context, uri, maxDimPx)
            if (bmp != null) return bmp
            if (attempt < 2) {
                try {
                    Thread.sleep(220L)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    private fun openImageBytes(context: Context, uri: Uri): ByteArray? {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.isNotEmpty()) return bytes
            }
        } catch (_: Throwable) {
        }
        try {
            context.contentResolver.openTypedAssetFileDescriptor(uri, "image/*", null)?.use { afd ->
                afd.createInputStream().use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.isNotEmpty()) return bytes
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun decodeBoundedBitmapOnce(context: Context, uri: Uri, maxDimPx: Int): Bitmap? {
        val rawBytes = openImageBytes(context, uri) ?: return null
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            if (w <= 0 || h <= 0) return null

            var sampleSize = 1
            while (w / sampleSize > maxDimPx || h / sampleSize > maxDimPx) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun computeBitmapFingerprint(bitmap: Bitmap): String {
        val thumb = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        return try {
            val pixels = IntArray(256)
            thumb.getPixels(pixels, 0, 16, 0, 0, 16, 16)
            val md = MessageDigest.getInstance("SHA-256")
            md.update("${bitmap.width}x${bitmap.height}:".toByteArray())
            for (p in pixels) {
                md.update((p ushr 24).toByte())
                md.update((p ushr 16).toByte())
                md.update((p ushr 8).toByte())
                md.update(p.toByte())
            }
            md.digest().take(12).joinToString("") { "%02x".format(it) }
        } finally {
            if (thumb !== bitmap) thumb.recycle()
        }
    }

    @Synchronized
    fun toggleClipboardPin(context: Context, id: Long) {
        val current = getClipboardEntries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return
        val item = current.removeAt(idx)
        val nowPinned = !item.pinned
        current.add(
            0,
            item.copy(
                pinned = nowPinned,
                createdAtMs = System.currentTimeMillis()
            )
        )
        val normalized = normalizeAndPurge(context, current)
        persistClipboardEntries(context, prefs(context), normalized)
    }

    @Synchronized
    fun deleteClipboardEntry(context: Context, id: Long): ClipboardEntry? {
        val sp = prefs(context)
        val current = getClipboardEntries(context)
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return null
        val removed = current.removeAt(idx)
        markKeysAsDeleted(sp, listOf(removed.dedupeKey))
        persistClipboardEntries(context, sp, current)
        return removed
    }

    /** Returns the pinned entries, which stay. */
    @Synchronized
    fun clearUnpinnedClipboard(context: Context): List<ClipboardEntry> {
        val sp = prefs(context)
        val (pinned, unpinned) = getClipboardEntries(context).partition { it.pinned }
        markKeysAsDeleted(sp, unpinned.map { it.dedupeKey })
        persistClipboardEntries(context, sp, pinned)
        return pinned
    }

    fun syncToRust(context: Context) {
        KrustBridge.updateConfig(
            autoCaps = isAutoCapsEnabled(context),
            backspaceByWord = isBackspaceByWordEnabled(context),
            density = context.resources.displayMetrics.density
        )
    }

    private const val KEY_GLIDE_TYPING_ENABLED = "glide_typing_enabled"
    private const val KEY_GLIDE_TRAIL_ENABLED = "glide_trail_enabled"

    fun isGlideTypingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GLIDE_TYPING_ENABLED, true)

    fun setGlideTypingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GLIDE_TYPING_ENABLED, enabled).apply()
    }

    fun isGlideTrailEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GLIDE_TRAIL_ENABLED, true)

    fun setGlideTrailEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GLIDE_TRAIL_ENABLED, enabled).apply()
    }

    private const val KEY_GLIDE_TRAIL_STYLE = "glide_trail_style"
    private const val KEY_GLIDE_TRAIL_COLOR = "glide_trail_color"

    const val GLIDE_TRAIL_STYLE_TAPERED = 0
    const val GLIDE_TRAIL_STYLE_SMOOTH = 1
    const val DEFAULT_GLIDE_TRAIL_COLOR = 0xFF4F8EF7.toInt()

    fun getGlideTrailStyle(context: Context): Int =
        prefs(context).getInt(KEY_GLIDE_TRAIL_STYLE, GLIDE_TRAIL_STYLE_TAPERED)
            .coerceIn(GLIDE_TRAIL_STYLE_TAPERED, GLIDE_TRAIL_STYLE_SMOOTH)

    fun setGlideTrailStyle(context: Context, style: Int) {
        prefs(context).edit()
            .putInt(KEY_GLIDE_TRAIL_STYLE, style.coerceIn(GLIDE_TRAIL_STYLE_TAPERED, GLIDE_TRAIL_STYLE_SMOOTH))
            .apply()
    }

    fun getGlideTrailColor(context: Context): Int =
        prefs(context).getInt(KEY_GLIDE_TRAIL_COLOR, DEFAULT_GLIDE_TRAIL_COLOR)

    fun setGlideTrailColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_GLIDE_TRAIL_COLOR, color).apply()
    }
}