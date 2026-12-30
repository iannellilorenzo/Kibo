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
    class Contents(val sizes: Map<Part, Int>, val counts: Result, val new: Result)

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
        val stored = KiboPrefs.prefs(context).all
        val dictionariesHere = ImportedDictionaries.list(context).mapTo(HashSet()) { it.displayName }
        val learnedHere = LearnedWords.words(context).keys
        val (newStickers, newTemplates) = stickers?.let { StickersBackup.countNew(context, it) } ?: (0 to 0)
        val new = Result(
            // Kibo notes down the icon by itself: a file without it leaves the one there is.
            settings = settings.count { (key, value) -> value != stored[key] && (value != null || key != ScreenSettings.KEY_APP_ICON) },
            personalWords = PersonalWords.countNew(words, PersonalWords.list(context)),
            dictionaries = (0 until dictionaries.length()).count { dictionaries.optJSONObject(it)?.optString("name") !in dictionariesHere },
            learnedWords = learnedWords.count { it !in learnedHere },
            clips = clips?.let { ClipBackup.countNew(context, it) } ?: 0,
            pictures = pictures?.let { PicturesBackup.countNew(context, it) } ?: 0,
            fonts = fonts?.let { FontsBackup.countNew(context, it) } ?: 0,
            stickers = newStickers,
            templates = newTemplates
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
        return Contents(parts.associateWith { sizeOf(root.opt(it.key)) }, counts, new)
    }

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
