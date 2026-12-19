package com.iannox.kibo

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.iannox.kibo.learning.LearnedVocabulary
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.Base64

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

    private const val KEY_TOOLBAR_ITEMS = "toolbar_items_v1"

    private const val KEY_CUSTOM_SYM1_CHARS = "custom_sym1_chars_v1"
    private const val KEY_CUSTOM_SYM2_CHARS = "custom_sym2_chars_v1"
    private const val KEY_CUSTOM_LETTER_CHARS = "custom_letter_chars_v1"

    const val THEME_DARK = 0
    const val THEME_AMOLED = 1
    const val THEME_LIGHT = 2
    const val THEME_DYNAMIC = 3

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

    /** Clamped to [min]..[max] both ways, so an old or imported value never escapes the range. */
    class IntSetting internal constructor(
        key: String,
        default: Int,
        val min: Int,
        val max: Int,
        group: SettingsGroup?,
        portable: Boolean,
        onChange: ((Context, Int) -> Unit)?
    ) : Setting<Int>(key, default, group, portable, onChange) {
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

    val ONE_HANDED = bool("one_handed", false, SettingsGroup.LAYOUT)

    val ONE_HANDED_RIGHT = bool("one_handed_right", true, SettingsGroup.LAYOUT)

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
    val EMOJI_DEFAULT_TONE = int("emoji_default_tone", 0, 0..5, SettingsGroup.LAYOUT)

    /** Background of the emoji panel's selected category; Material You themes take the wallpaper's accent. */
    val EMOJI_TAB_COLOR = int("emoji_tab_color", DEFAULT_SUGGESTION_ACCENT_COLOR, group = SettingsGroup.LAYOUT)

    /** Background of the emoji panel's ABC key, dark in every theme so the way back stands out. */
    val EMOJI_ABC_COLOR = int("emoji_abc_color", DEFAULT_EMOJI_ABC_COLOR, group = SettingsGroup.LAYOUT)

    val KEY_SOUND = bool("key_sound_enabled", false, SettingsGroup.FEEDBACK)

    const val DEFAULT_SYM1_CHARS = "@#€_&-+()/*\"':;!?,.";
    const val DEFAULT_SYM2_CHARS = "~`|•√π÷×§Δ£¢$¥^°={}\\%©®™✓[]<>";

    internal const val KEY_BLOCKED_WORDS = "blocked_words"
    internal const val KEY_KEPT_WORDS = "kept_words"
    internal const val KEY_LEARNED_WORDS = "learned_words_v1"

    private const val KEY_ACTIVE_LANGUAGE = "active_language_code"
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

    /** The dictionaries of every language are loaded already: switching only tells the engine which to use. */
    @Synchronized
    fun setActiveLanguage(context: Context, langCode: String) {
        val language = normalizeLangCode(langCode)
        prefs(context).edit().putString(KEY_ACTIVE_LANGUAGE, language).apply()
        KrustBridge.safeSetActiveLanguageMask(languageToMask(language))
    }

    // No group: a reset would reload every dictionary.
    val BASE_DICT_ENABLED = bool("base_dict_enabled", true, group = null)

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
            val id = nextId().toString()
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
            id = nextId().toString(),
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
                                id = nextId().toString(),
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

    val SUGGESTIONS_ENABLED = bool("suggestions_enabled", true, SettingsGroup.TYPING)

    val AUTO_CORRECT_ENABLED = bool("auto_correct_enabled", true, SettingsGroup.TYPING)

    /** Whether a word that names an emoji offers it in the suggestion bar. */
    val EMOJI_SUGGESTIONS = bool("emoji_suggestions", true, SettingsGroup.TYPING)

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
    private const val MAX_LEARNED_FREQ = 25_000
    private const val MAX_LEARNED_WORDS = 300

    /** Least recently reinforced first. */
    fun getLearnedWords(context: Context): Map<String, LearnedWord> =
        parseLearnedWords(prefs(context).getString(KEY_LEARNED_WORDS, null).orEmpty())

    private fun parseLearnedWords(raw: String): Map<String, LearnedWord> {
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
            freq = ((previous?.freq ?: NEW_LEARNED_FREQ) + boost).coerceAtMost(MAX_LEARNED_FREQ),
            languages = previous?.languages.orEmpty() + getActiveLanguage(context)
        )
        current[clean] = learned

        // The most recently reinforced ones stay.
        val trimmed = current.entries.toList().takeLast(MAX_LEARNED_WORDS).associate { it.key to it.value }
        prefs(context).edit().putString(KEY_LEARNED_WORDS, serializeLearnedWords(trimmed)).apply()

        if (!learned.confirmed) return
        // The engine gets the whole frequency once, as a reload would, then each boost.
        KrustBridge.safeLearnWord(clean, if (previous?.confirmed == true) boost else learned.freq)
    }

    /** Takes back the [boost] of [recordLearnedWord], for a word the keyboard wrote and the user undid. */
    @Synchronized
    fun unlearnWord(context: Context, rawWord: String, boost: Int) {
        val word = KrustBridge.safeLearnableWord(rawWord.trim().lowercase())
        val current = LinkedHashMap(getLearnedWords(context))
        val previous = current[word] ?: return
        val left = previous.copy(freq = previous.freq - boost)
        if (left.freq > NEW_LEARNED_FREQ) current[word] = left else current.remove(word)
        prefs(context).edit().putString(KEY_LEARNED_WORDS, serializeLearnedWords(current)).apply()
        // Unconfirmed words never reach the engine, so one that is so again leaves it altogether.
        if (previous.confirmed) KrustBridge.safeUnlearnWord(word, if (left.confirmed) boost else previous.freq)
    }

    /** Adds the words another phone [saved]. Returns how many of them are known now. */
    @Synchronized
    fun mergeLearnedWords(context: Context, saved: String): Int {
        val incoming = parseLearnedWords(saved).filterKeys(::isWordSpelling)
            .mapValues { it.value.copy(freq = it.value.freq.coerceIn(NEW_LEARNED_FREQ, MAX_LEARNED_FREQ)) }
        val merged = mergeOlder(getLearnedWords(context), incoming, MAX_LEARNED_WORDS) { here, there ->
            LearnedWord(maxOf(here.freq, there.freq), here.languages + there.languages)
        }
        prefs(context).edit().putString(KEY_LEARNED_WORDS, serializeLearnedWords(merged)).apply()
        return incoming.keys.count { it in merged }
    }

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

    internal const val KEY_WORD_HISTORY = "word_history_v1"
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
        return parseCounts(prefs(context).getString(KEY_WORD_HISTORY, null)).also { wordHistoryCache = it }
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

    /** Adds the word pairs another phone [saved]. The engine takes them in on its next reload. */
    @Synchronized
    fun mergeWordHistory(context: Context, saved: String) {
        val history = wordHistory(context)
        val merged = mergeOlder(history, parseCounts(saved).filterValues { it > 0 }, MAX_WORD_HISTORY_PAIRS) { here, there ->
            maxOf(here, there)
        }
        history.clear()
        history.putAll(merged)
        prefs(context).edit().putString(KEY_WORD_HISTORY, serializeCounts(history)).apply()
    }

    // Written after every word, thousands of entries at a time: no string for each of them.
    internal fun serializeCounts(map: Map<String, Int>): String = buildString(map.size * 20) {
        for ((key, count) in map) {
            if (isNotEmpty()) append(ENTRY_SEP)
            append(key).append(SEP).append(count)
        }
    }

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
    fun getBlockedWords(context: Context): Set<String> = parseWordLines(prefs(context).getString(KEY_BLOCKED_WORDS, null))

    internal fun parseWordLines(stored: String?): Set<String> =
        stored?.split('\n')?.filterTo(LinkedHashSet()) { it.isNotEmpty() } ?: emptySet()

    @Synchronized
    fun setBlockedWords(context: Context, words: Collection<String>) {
        prefs(context).edit().putString(KEY_BLOCKED_WORDS, words.joinToString("\n")).apply()
        KrustBridge.safeSetBlockedWords(words)
    }

    /** Learned words the user said are spelled as meant, though one slip from a dictionary word. */
    fun getKeptWords(context: Context): Set<String> = parseWordLines(prefs(context).getString(KEY_KEPT_WORDS, null))

    @Synchronized
    fun addKeptWords(context: Context, words: Collection<String>) {
        val kept = getKeptWords(context) + words.map { it.trim().lowercase() }
        prefs(context).edit().putString(KEY_KEPT_WORDS, kept.joinToString("\n")).apply()
    }

    @Synchronized
    fun clearLearnedWords(context: Context) {
        wordHistory(context).clear()
        prefs(context).edit().remove(KEY_LEARNED_WORDS).remove(KEY_WORD_HISTORY).apply()
    }

    data class ToolbarTool(
        val id: String,
        val action: ToolAction,
        val title: Int,
        val iconRes: Int = 0,
        val textLabel: String? = null
    )

    data class ToolbarItemConfig(
        val tool: ToolbarTool,
        var enabled: Boolean
    )

    val ALL_TOOLBAR_TOOLS: List<ToolbarTool> = listOf(
        ToolbarTool("emoji", KeyboardTool.EMOJI, R.string.emoji, R.drawable.ic_key_emoji),
        ToolbarTool("clipboard", KeyboardTool.CLIPBOARD, R.string.tool_clipboard, R.drawable.ic_tb_clipboard),
        ToolbarTool("one_handed", KeyboardTool.ONE_HANDED, R.string.one_handed_mode, R.drawable.ic_tb_one_handed),
        ToolbarTool("undo", EditorTool.UNDO, R.string.undo, R.drawable.ic_tb_undo),
        ToolbarTool("redo", EditorTool.REDO, R.string.tool_redo, R.drawable.ic_tb_redo),
        ToolbarTool("cursor_left", EditorTool.CURSOR_LEFT, R.string.tool_cursor_left, R.drawable.ic_tb_left),
        ToolbarTool("cursor_right", EditorTool.CURSOR_RIGHT, R.string.tool_cursor_right, R.drawable.ic_tb_right),
        ToolbarTool("select_mode", EditorTool.TOGGLE_SELECT, R.string.tool_select_mode, R.drawable.ic_tb_select_mode),
        ToolbarTool("select_word", EditorTool.SELECT_WORD, R.string.tool_select_word, R.drawable.ic_tb_select_word),
        ToolbarTool("select_all", EditorTool.SELECT_ALL, R.string.tool_select_all, R.drawable.ic_tb_select_all),
        ToolbarTool("cut", EditorTool.CUT, R.string.tool_cut, R.drawable.ic_tb_cut),
        ToolbarTool("copy", EditorTool.COPY, R.string.copy, R.drawable.ic_tb_copy),
        ToolbarTool("paste", EditorTool.PASTE, R.string.tool_paste, R.drawable.ic_tb_paste),
        ToolbarTool("forward_delete", EditorTool.FORWARD_DELETE, R.string.tool_forward_delete, textLabel = "del"),
        ToolbarTool("word_left", EditorTool.WORD_LEFT, R.string.tool_word_left, R.drawable.ic_tb_word_left),
        ToolbarTool("word_right", EditorTool.WORD_RIGHT, R.string.tool_word_right, R.drawable.ic_tb_word_right),
        ToolbarTool("line_start", EditorTool.LINE_START, R.string.tool_line_start, R.drawable.ic_tb_line_start),
        ToolbarTool("line_end", EditorTool.LINE_END, R.string.tool_line_end, R.drawable.ic_tb_line_end),
        ToolbarTool("settings", KeyboardTool.SETTINGS, R.string.tool_settings, R.drawable.ic_tb_settings)
    )

    private val TOOL_BY_ID: Map<String, ToolbarTool> = ALL_TOOLBAR_TOOLS.associateBy { it.id }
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

    private const val SETTINGS_FILE_FORMAT = "kibo-settings"
    private const val LEARNED_IN_BACKUP = "learned"

    /**
     * Settings carried by export/import, with the type they are stored as ('b'oolean, 'i'nt,
     * 's'tring). Learned words, dictionaries, shortcuts and clipboard are user data and stay out.
     * Import checks each value against this type, since a mismatch would make the getter throw.
     */
    private fun portableSettings(): Map<String, Char> =
        settings.filter { it.portable }.associate { it.key to it.type } +
            SettingsGroup.entries.associate { it.lockKey to 'b' } +
            (listOf(
                KEY_TOOLBAR_ITEMS, KEY_CUSTOM_SYM1_CHARS, KEY_CUSTOM_SYM2_CHARS, KEY_CUSTOM_LETTER_CHARS,
                KEY_SWIPE_UP_CHOICES, KEY_AUTO_PAIRS, KEY_RECENT_COLORS, KEY_GLIDE_CALIBRATION, KEY_GLIDE_CALIBRATION_RESULT
            ) + SUPPORTED_LANGUAGES.map(::letterRowsKey)).associateWith { 's' }

    /**
     * Every setting the user changed, as JSON; untouched ones keep following future defaults.
     * Personal words, imported dictionaries and what Kibo learned ride along only when asked for.
     */
    fun exportSettings(
        context: Context,
        includePersonalWords: Boolean,
        includeDictionaries: Boolean,
        includeLearned: Boolean
    ): String {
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
        if (includeLearned) {
            root.put(LEARNED_IN_BACKUP, JSONObject().apply {
                for (key in LearnedVocabulary.storedIn) stored[key]?.let { put(key, it) }
            })
        }
        return root.toString(2)
    }

    data class ImportResult(val settings: Int, val personalWords: Int, val dictionaries: Int, val learnedWords: Int)

    /**
     * Applies a file from [exportSettings], or returns null if it is not one. Settings the file
     * leaves out were at their default when exported, so they are reset too; personal words,
     * dictionaries and learned words are added to the ones already here.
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
        return ImportResult(
            parsed.values.count { it != null },
            words.size,
            importBackupDictionaries(context, root),
            LearnedVocabulary.merge(context, parseLearned(root))
        )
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

    internal fun parseLearned(json: String): Map<String, String> = parseRoot(json)?.let(::parseLearned).orEmpty()

    private fun parseLearned(root: JSONObject): Map<String, String> {
        val learned = root.optJSONObject(LEARNED_IN_BACKUP) ?: return emptyMap()
        return LearnedVocabulary.storedIn.mapNotNull { key -> (learned.opt(key) as? String)?.let { key to it } }.toMap()
    }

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
            current.add(0, entry.copy(id = nextId().toString()))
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

    val THEME_MODE = int("theme_mode", THEME_DYNAMIC, THEME_DARK..THEME_DYNAMIC, SettingsGroup.APPEARANCE)

    val KEY_BORDERS = bool("key_borders", false, SettingsGroup.APPEARANCE)

    val KEY_PREVIEW = bool("key_preview", true, SettingsGroup.APPEARANCE)

    val TOOLBAR_ENABLED = bool("toolbar_enabled", true, SettingsGroup.TOOLBAR)

    val TOOLBAR_MULTI_ROW = bool("toolbar_multi_row", false, SettingsGroup.TOOLBAR)

    /** The toolbar sits in the suggestion row, shown while there is nothing to suggest. */
    val TOOLBAR_SHARED_ROW = bool("toolbar_shared_row", false, SettingsGroup.TOOLBAR)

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

    /** The tools the toolbar shows, in the user's order. */
    fun getVisibleToolbarTools(context: Context): List<ToolbarTool> =
        getToolbarConfig(context).filter { it.enabled }.map { it.tool }

    fun saveToolbarConfig(context: Context, items: List<ToolbarItemConfig>) {
        val serialized = items.joinToString(",") { "${it.tool.id}:${if (it.enabled) "1" else "0"}" }
        prefs(context).edit().putString(KEY_TOOLBAR_ITEMS, serialized).apply()
    }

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

    val LONG_PRESS_DELAY_MS = int("long_press_delay_ms", 220, 50..300, SettingsGroup.FEEDBACK)

    val NUMPAD_LONG_PRESS_MS = int("numpad_long_press_ms", 280, 100..600, SettingsGroup.FEEDBACK)

    val HAPTIC_ENABLED = bool("haptic_enabled", true, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_DND = bool("haptic_mute_dnd", true, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_VIBRATE = bool("haptic_mute_vibrate", false, SettingsGroup.FEEDBACK)

    val HAPTIC_MUTE_SILENT = bool("haptic_mute_silent", true, SettingsGroup.FEEDBACK)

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

    private fun groupKeys(group: SettingsGroup): List<String> =
        settings.filter { it.group == group }.map { it.key } + when (group) {
            SettingsGroup.APPEARANCE -> listOf(KEY_SWIPE_UP_CHOICES)
            SettingsGroup.LAYOUT -> listOf(KEY_CUSTOM_SYM1_CHARS, KEY_CUSTOM_SYM2_CHARS, KEY_CUSTOM_LETTER_CHARS) +
                SUPPORTED_LANGUAGES.map(::letterRowsKey)
            SettingsGroup.TOOLBAR -> listOf(KEY_TOOLBAR_ITEMS)
            SettingsGroup.TYPING -> listOf(KEY_AUTO_PAIRS)
            SettingsGroup.GLIDE -> listOf(
                KEY_GLIDE_CALIBRATION, KEY_GLIDE_CALIBRATION_RESULT, KEY_GLIDE_TUNED_AT, KEY_GLIDE_TUNED_AUTO
            )
            SettingsGroup.CLIPBOARD, SettingsGroup.FEEDBACK -> emptyList()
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

    // Reading the history drops what the new limits no longer allow.
    private val trimClipboard: (Context, Int) -> Unit = { context, _ -> ClipboardHistory.entries(context) }

    val CLIPBOARD_MAX_ITEMS = int("clipboard_max_items", 20, 1..50, SettingsGroup.CLIPBOARD, onChange = trimClipboard)

    val CLIPBOARD_TTL_MINUTES = int(
        "clipboard_ttl_minutes",
        10,
        1..120,
        SettingsGroup.CLIPBOARD,
        onChange = trimClipboard
    )

    fun isClipboardTtlKey(key: String?): Boolean =
        key == CLIPBOARD_TTL_MINUTES.key || key == CLIPBOARD_PINNED_TTL_MINUTES.key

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
    }

    val GLIDE_TYPING_ENABLED = bool("glide_typing_enabled", true, SettingsGroup.GLIDE)

    val GLIDE_TRAIL_ENABLED = bool("glide_trail_enabled", true, SettingsGroup.GLIDE)

    const val GLIDE_TRAIL_STYLE_TAPERED = 0
    const val GLIDE_TRAIL_STYLE_SMOOTH = 1
    const val DEFAULT_GLIDE_TRAIL_COLOR = 0xFF4F8EF7.toInt()

    val GLIDE_TRAIL_STYLE = int(
        "glide_trail_style",
        GLIDE_TRAIL_STYLE_TAPERED,
        GLIDE_TRAIL_STYLE_TAPERED..GLIDE_TRAIL_STYLE_SMOOTH,
        SettingsGroup.GLIDE
    )

    val GLIDE_TRAIL_COLOR = int("glide_trail_color", DEFAULT_GLIDE_TRAIL_COLOR, group = SettingsGroup.GLIDE)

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
