package com.iannox.kibo.settings

import android.content.Context
import com.iannox.kibo.DictionaryEngine
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.LearningEngine
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipBackup
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWords
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.Languages
import com.iannox.kibo.words.PersonalWord
import com.iannox.kibo.words.PersonalWords
import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The settings file: written by one phone, read by another. */
object SettingsBackup {
    private const val FORMAT = "kibo-settings"

    /** What a file may have, each with its name and its [key] there. All but the settings are added to what is already here. */
    enum class Part(val title: Int, val key: String) {
        SETTINGS(R.string.backup_settings, "values"),
        PERSONAL_WORDS(R.string.personal_dictionary_and_shortcuts, "personalWords"),
        DICTIONARIES(R.string.imported_dictionaries, "dictionaries"),
        LEARNED(R.string.learned_removed_held_words, "learned"),
        CLIPS(R.string.backup_clips, "clips"),
        PICTURES(R.string.backup_pictures, "pictures"),
        FONTS(R.string.backup_fonts, "fonts"),
        STICKERS(R.string.page_stickers, "stickers")
    }

    /** What a file has or brought in, by kind. */
    data class Result(
        val settings: Int,
        val personalWords: Int = 0,
        val dictionaries: Int = 0,
        val learnedWords: Int = 0,
        val clips: Int = 0,
        val pictures: Int = 0,
        val fonts: Int = 0,
        val stickers: Int = 0,
        val templates: Int = 0,
        /** For which there was no room. */
        val templatesLeftOut: Int = 0
    )

    /**
     * What a file has: each part with how many characters it takes, how many things there are in it, and how many of them
     * are not here yet or, of the settings, would change.
     */
    class Contents(val sizes: Map<Part, Int>, val counts: Result, val new: Result, val hasBrokenStickers: Boolean)

    /** What a part of a file would add, in words or in [pictures], and how many [more] of them are not told. */
    class News(val names: List<String> = emptyList(), val pictures: List<ByteArray> = emptyList(), val templates: Int = 0, val more: Int = 0)

    // As many as anyone would look through, and the memory hold.
    private const val MAX_NAMES = 300
    private const val MAX_PICTURES = 60

    /**
     * Every setting the user changed, as JSON; untouched ones keep following future defaults.
     * The other parts ride along only when asked for, of the pinned clips those the user chose.
     */
    fun export(context: Context, also: Set<Part>): String {
        val root = JSONObject().put("format", FORMAT).put("version", 2)
        for (part in Part.entries) if (part == Part.SETTINGS || part in also) root.putOpt(part.key, contentOf(context, part))
        return root.toString(2)
    }

    /** How many characters [part] takes in a file, 0 if there is nothing of it. Not for the main thread. */
    fun sizeOf(context: Context, part: Part): Int = sizeOf(contentOf(context, part))

    private fun sizeOf(content: Any?): Int = when (content) {
        is JSONObject -> if (content.length() == 0) 0 else content.toString(2).length
        is JSONArray -> if (content.length() == 0) 0 else content.toString(2).length
        else -> 0
    }

    private fun contentOf(context: Context, part: Part): Any? = when (part) {
        Part.SETTINGS -> settings(context)
        Part.PERSONAL_WORDS -> personalWords(context)
        Part.DICTIONARIES -> dictionaries(context)
        Part.LEARNED -> stored(context, LearnedVocabulary.storedIn)
        Part.CLIPS -> ClipBackup.export(context)
        Part.PICTURES -> PicturesBackup.export(context)
        Part.FONTS -> FontsBackup.export(context)
        Part.STICKERS -> StickersBackup.export(context)
    }

    private fun settings(context: Context): JSONObject {
        CustomLayouts.migrateLegacyLetters(context)
        return stored(context, KiboPrefs.portableSettings().keys)
    }

    private fun stored(context: Context, keys: Collection<String>) = JSONObject().apply {
        val stored = KiboPrefs.prefs(context).all
        for (key in keys) stored[key]?.let { put(key, it) }
    }

    private fun personalWords(context: Context) = JSONArray().apply {
        for (p in PersonalWords.list(context)) {
            put(JSONObject()
                .put("word", p.word)
                .put("languages", p.languages.joinToString(","))
                .put("shortcut", p.shortcut))
        }
    }

    private fun dictionaries(context: Context) = JSONArray().apply {
        val dir = ImportedDictionaries.dir(context)
        for (d in ImportedDictionaries.list(context)) {
            val bytes = orNull { File(dir, d.fileName).readBytes() } ?: continue
            put(JSONObject()
                .put("name", d.displayName)
                .put("languages", d.languages.joinToString(","))
                .put("enabled", d.enabled)
                .put("data", Base64.getEncoder().encodeToString(bytes)))
        }
    }

    /**
     * Applies the [parts] wanted of a file from [export], or returns null if it is not one. Settings the file leaves out
     * were at their default when exported, so they are reset too; personal words, dictionaries,
     * learned words, clips, pictures, fonts and stickers are added to the ones already here.
     */
    fun import(
        context: Context,
        json: String,
        dictionaries: DictionaryEngine = KrustBridge,
        learning: LearningEngine = KrustBridge,
        parts: Set<Part> = Part.entries.toSet(),
        keepSticker: (ByteArray) -> String? = { Stickers.restore(context, it) },
        isPicture: (ByteArray) -> Boolean = PicturesBackup::isPicture
    ): Result? {
        val root = parseRoot(json) ?: return null
        val parsed = if (Part.SETTINGS in parts) parseValues(root.getJSONObject(Part.SETTINGS.key)) else emptyMap()
        val themes = if (OwnThemes.KEY in parsed) parsed[OwnThemes.KEY] as? String else OwnThemes.stored(context)
        // Before the settings, which have the keyboard look for them.
        val pictures = root.optJSONObject(Part.PICTURES.key)?.takeIf { Part.PICTURES in parts }
            ?.let { PicturesBackup.import(context, it, OwnThemes.photosIn(themes), isPicture) } ?: 0
        val fonts = root.optJSONArray(Part.FONTS.key)?.takeIf { Part.FONTS in parts }
            ?.let { FontsBackup.import(it) { number, font -> orNull { KeyFonts.restore(context, number, font) } == true } } ?: 0
        // After the fonts, which the templates are written in.
        val stickers = root.optJSONObject(Part.STICKERS.key)?.takeIf { Part.STICKERS in parts }?.let { StickersBackup.import(context, it, keepSticker) }
        val editor = KiboPrefs.prefs(context).edit()
        for ((key, value) in parsed) {
            when (value) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.apply()
        return Result(
            parsed.values.count { it != null },
            if (Part.PERSONAL_WORDS in parts) PersonalWords.merge(context, parsePersonalWords(root)) else 0,
            if (Part.DICTIONARIES in parts) importDictionaries(context, root, dictionaries) else 0,
            if (Part.LEARNED in parts) LearnedVocabulary.merge(context, parseLearned(root), learning) else 0,
            root.optJSONObject(Part.CLIPS.key)?.takeIf { Part.CLIPS in parts }?.let { ClipBackup.import(context, it) } ?: 0,
            pictures,
            fonts,
            stickers = stickers?.added ?: 0,
            templates = stickers?.templates?.added ?: 0,
            templatesLeftOut = stickers?.templates?.leftOut ?: 0
        )
    }

    /** What a file from [export] has, or null if it is not one. */
    fun contentsOf(context: Context, json: String): Contents? {
        val root = parseRoot(json) ?: return null
        val settings = parseValues(root.getJSONObject(Part.SETTINGS.key))
        val words = parsePersonalWords(root)
        val dictionaries = root.optJSONArray(Part.DICTIONARIES.key) ?: JSONArray()
        val learned = parseLearned(root)
        val learnedWords = LearnedVocabulary.wordsIn(learned)
        val clips = root.optJSONObject(Part.CLIPS.key)
        val pictures = root.optJSONObject(Part.PICTURES.key)
        val fonts = root.optJSONArray(Part.FONTS.key)
        val stickers = root.optJSONObject(Part.STICKERS.key)
        val counts = Result(
            settings = settings.values.count { it != null },
            personalWords = words.size,
            dictionaries = dictionaries.length(),
            learnedWords = learnedWords.size,
            clips = clips?.let(ClipBackup::count) ?: 0,
            pictures = pictures?.let(PicturesBackup::count) ?: 0,
            fonts = fonts?.length() ?: 0,
            stickers = stickers?.optInt(StickersBackup.STICKERS) ?: 0,
            templates = stickers?.optInt(StickersBackup.TEMPLATES) ?: 0
        )
        val newStickers = stickers?.let { StickersBackup.findNew(context, it) }
        val new = Result(
            settings = changesTo(context, settings).size,
            personalWords = PersonalWords.newOf(words, PersonalWords.list(context)).size,
            dictionaries = newDictionaries(context, root).size,
            learnedWords = newLearned(context, root).size,
            clips = clips?.let { ClipBackup.newOf(context, it).size } ?: 0,
            pictures = pictures?.let { PicturesBackup.newOf(context, it).size } ?: 0,
            fonts = fonts?.let { FontsBackup.newOf(context, it).size } ?: 0,
            stickers = newStickers?.first ?: 0,
            templates = newStickers?.second ?: 0
        )
        val parts = Part.entries.filter { part ->
            when (part) {
                Part.SETTINGS -> true
                Part.PERSONAL_WORDS -> counts.personalWords > 0
                Part.DICTIONARIES -> counts.dictionaries > 0
                // Those removed or held are no learned words, but come along.
                Part.LEARNED -> learned.isNotEmpty()
                Part.CLIPS, Part.PICTURES, Part.FONTS, Part.STICKERS -> root.has(part.key)
            }
        }
        return Contents(parts.associateWith { sizeOf(root.opt(it.key)) }, counts, new, stickers != null && newStickers == null)
    }

    /** The settings of a file from [export] that are not as here, with what each would be: null for how Kibo came. Not for the main thread. */
    fun changesIn(context: Context, json: String): Map<String, Any?> = parseSettings(json)?.let { changesTo(context, it) }.orEmpty()

    private fun changesTo(context: Context, settings: Map<String, Any?>): Map<String, Any?> {
        val stored = KiboPrefs.prefs(context).all
        // One put back by hand is stored as it came.
        val defaults = KiboPrefs.areas.flatMap { it.settings }.associate { it.key to it.default } + SettingsGroup.lockKeys.associateWith { false }
        // Two of them may be one icon.
        fun meaning(key: String, value: Any?) =
            if (key == ScreenSettings.KEY_APP_ICON) AppIcon.entries.find { it.alias == value }?.offered else value ?: defaults[key]
        fun changes(key: String, value: Any?) = meaning(key, value) != meaning(key, stored[key])
        // Kibo notes down the icon by itself: a file without it leaves the one there is.
        return settings.filter { (key, value) -> changes(key, value) && (value != null || key != ScreenSettings.KEY_APP_ICON) }
    }

    private fun newDictionaries(context: Context, root: JSONObject): List<String> {
        val dictionaries = root.optJSONArray(Part.DICTIONARIES.key) ?: return emptyList()
        val here = ImportedDictionaries.list(context).mapTo(HashSet()) { it.displayName }
        return (0 until dictionaries.length()).mapNotNull { dictionaries.optJSONObject(it)?.optString("name") }.filter { it !in here }
    }

    private fun newLearned(context: Context, root: JSONObject): Set<String> =
        LearnedVocabulary.wordsIn(parseLearned(root)) - LearnedWords.words(context).keys

    /** What the [part] of a file from [export] has that is not here yet; of the settings see [changesIn]. Not for the main thread. */
    fun newIn(context: Context, json: String, part: Part): News {
        val root = parseRoot(json) ?: return News()
        return when (part) {
            Part.SETTINGS -> News()
            Part.PERSONAL_WORDS -> named(PersonalWords.newOf(parsePersonalWords(root), PersonalWords.list(context)).map {
                if (it.shortcut.isEmpty()) it.word else "${it.word}  ·  ${it.shortcut}"
            })
            Part.DICTIONARIES -> named(newDictionaries(context, root))
            Part.LEARNED -> named(newLearned(context, root).sorted())
            Part.CLIPS -> {
                val (texts, pictures) = root.optJSONObject(part.key)?.let { ClipBackup.newOf(context, it) }.orEmpty().partition { (_, picture) -> picture == null }
                pictured(pictures.mapNotNull { (_, picture) -> picture }, named(texts.map { (text, _) -> text }))
            }
            Part.PICTURES -> pictured(root.optJSONObject(part.key)?.let { PicturesBackup.newOf(context, it) }.orEmpty())
            Part.FONTS -> named(root.optJSONArray(part.key)?.let { FontsBackup.newOf(context, it) }.orEmpty())
            Part.STICKERS -> {
                val pictures = ArrayList<ByteArray>()
                val found = root.optJSONObject(part.key)?.let { StickersBackup.findNew(context, it) { new -> if (pictures.size < MAX_PICTURES) pictures += new } }
                News(pictures = pictures, templates = found?.second ?: 0, more = (found?.first ?: 0) - pictures.size)
            }
        }
    }

    private fun named(names: List<String>) = News(names.take(MAX_NAMES), more = (names.size - MAX_NAMES).coerceAtLeast(0))

    private fun pictured(pictures: List<() -> ByteArray?>, names: News = News()) =
        News(names.names, pictures.take(MAX_PICTURES).mapNotNull { it() }, more = names.more + (pictures.size - MAX_PICTURES).coerceAtLeast(0))

    private fun parseRoot(json: String): JSONObject? {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return null
        }
        return root.takeIf { it.optString("format") == FORMAT && it.optJSONObject(Part.SETTINGS.key) != null }
    }

    /**
     * What [import] would write: a value per setting in the file, null for each one it leaves out
     * (reset), and no entry for a wrongly typed value, which keeps the current one.
     */
    internal fun parseSettings(json: String): Map<String, Any?>? =
        parseRoot(json)?.let { parseValues(it.getJSONObject(Part.SETTINGS.key)) }

    private fun parseValues(values: JSONObject): Map<String, Any?> {
        val parsed = HashMap<String, Any?>()
        for ((key, type) in KiboPrefs.portableSettings()) {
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

    internal fun parsePersonalWords(json: String): List<PersonalWord> =
        parseRoot(json)?.let(::parsePersonalWords).orEmpty()

    private fun parsePersonalWords(root: JSONObject): List<PersonalWord> {
        val array = root.optJSONArray(Part.PERSONAL_WORDS.key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val word = cleanEntryField(obj.optString("word"))
            if (word.isEmpty()) return@mapNotNull null
            PersonalWord(
                id = "",
                word = word,
                languages = Languages.parseSet(obj.optString("languages")),
                shortcut = cleanEntryField(obj.optString("shortcut"))
            )
        }
    }

    internal fun parseLearned(json: String): Map<String, String> = parseRoot(json)?.let(::parseLearned).orEmpty()

    private fun parseLearned(root: JSONObject): Map<String, String> {
        val learned = root.optJSONObject(Part.LEARNED.key) ?: return emptyMap()
        return LearnedVocabulary.storedIn.mapNotNull { key -> (learned.opt(key) as? String)?.let { key to it } }.toMap()
    }

    /**
     * A dictionary whose name is already here is skipped, so importing twice adds nothing. Two of the
     * same name inside the file are two dictionaries: nothing stops the user from importing both.
     */
    private fun importDictionaries(context: Context, root: JSONObject, engine: DictionaryEngine): Int {
        val array = root.optJSONArray(Part.DICTIONARIES.key) ?: return 0
        val existing = ImportedDictionaries.list(context).mapTo(HashSet()) { it.displayName }
        var imported = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            if (name.isBlank() || name in existing) continue
            val bytes = try {
                Base64.getDecoder().decode(obj.optString("data"))
            } catch (_: IllegalArgumentException) {
                continue
            }
            val languages = Languages.parseSet(obj.optString("languages"))
            val dict = ImportedDictionaries.import(context, bytes, name, languages, engine) ?: continue
            if (!obj.optBoolean("enabled", true)) ImportedDictionaries.toggle(context, dict.id)
            imported++
        }
        return imported
    }
}
