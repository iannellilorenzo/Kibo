package com.iannox.kibo.settings

import android.content.Context
import com.iannox.kibo.DictionaryEngine
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.LearningEngine
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipBackup
import com.iannox.kibo.keyboard.CustomLayouts
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.themes.OwnThemes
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
    private const val LEARNED = "learned"
    private const val CLIPS = "clips"
    private const val PICTURES = "pictures"

    /** What a file may have, each with its name. All but the settings are added to what is already here. */
    enum class Part(val title: Int) {
        SETTINGS(R.string.backup_settings),
        PERSONAL_WORDS(R.string.personal_dictionary_and_shortcuts),
        DICTIONARIES(R.string.imported_dictionaries),
        LEARNED(R.string.learned_removed_held_words),
        CLIPS(R.string.backup_clips),
        PICTURES(R.string.backup_pictures)
    }

    /** What a file brought in, by kind. */
    data class Result(val settings: Int, val personalWords: Int, val dictionaries: Int, val learnedWords: Int, val clips: Int, val pictures: Int)

    /**
     * Every setting the user changed, as JSON; untouched ones keep following future defaults.
     * The other parts ride along only when asked for, of the pinned clips those the user chose.
     */
    fun export(context: Context, also: Set<Part>): String {
        CustomLayouts.migrateLegacyLetters(context)
        val stored = KiboPrefs.prefs(context).all
        val values = JSONObject()
        for (key in KiboPrefs.portableSettings().keys) {
            stored[key]?.let { values.put(key, it) }
        }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", 2)
            .put("values", values)
        if (Part.PERSONAL_WORDS in also) root.put("personalWords", personalWords(context))
        if (Part.DICTIONARIES in also) root.put("dictionaries", dictionaries(context))
        if (Part.LEARNED in also) {
            root.put(LEARNED, JSONObject().apply {
                for (key in LearnedVocabulary.storedIn) stored[key]?.let { put(key, it) }
            })
        }
        if (Part.CLIPS in also) root.putOpt(CLIPS, ClipBackup.export(context))
        if (Part.PICTURES in also) root.putOpt(PICTURES, PicturesBackup.export(context))
        return root.toString(2)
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
     * learned words, clips and pictures are added to the ones already here.
     */
    fun import(
        context: Context,
        json: String,
        dictionaries: DictionaryEngine = KrustBridge,
        learning: LearningEngine = KrustBridge,
        parts: Set<Part> = Part.entries.toSet(),
        isPicture: (ByteArray) -> Boolean = PicturesBackup::isPicture
    ): Result? {
        val root = parseRoot(json) ?: return null
        val parsed = if (Part.SETTINGS in parts) parseValues(root.getJSONObject("values")) else emptyMap()
        val themes = if (OwnThemes.KEY in parsed) parsed[OwnThemes.KEY] as? String else OwnThemes.stored(context)
        // Before the settings, which have the keyboard look for them.
        val pictures = root.optJSONObject(PICTURES)?.takeIf { Part.PICTURES in parts }
            ?.let { PicturesBackup.import(context, it, OwnThemes.photosIn(themes), isPicture) } ?: 0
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
        val words = if (Part.PERSONAL_WORDS in parts) parsePersonalWords(root) else emptyList()
        PersonalWords.merge(context, words)
        return Result(
            parsed.values.count { it != null },
            words.size,
            if (Part.DICTIONARIES in parts) importDictionaries(context, root, dictionaries) else 0,
            if (Part.LEARNED in parts) LearnedVocabulary.merge(context, parseLearned(root), learning) else 0,
            root.optJSONObject(CLIPS)?.takeIf { Part.CLIPS in parts }?.let { ClipBackup.import(context, it) } ?: 0,
            pictures
        )
    }

    /** What a file from [export] has, or null if it is not one. */
    fun partsOf(json: String): List<Part>? {
        val root = parseRoot(json) ?: return null
        return Part.entries.filter { part ->
            when (part) {
                Part.SETTINGS -> true
                Part.PERSONAL_WORDS -> parsePersonalWords(root).isNotEmpty()
                Part.DICTIONARIES -> (root.optJSONArray("dictionaries")?.length() ?: 0) > 0
                Part.LEARNED -> parseLearned(root).isNotEmpty()
                Part.CLIPS -> root.has(CLIPS)
                Part.PICTURES -> root.has(PICTURES)
            }
        }
    }

    private fun parseRoot(json: String): JSONObject? {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return null
        }
        return root.takeIf { it.optString("format") == FORMAT && it.optJSONObject("values") != null }
    }

    /**
     * What [import] would write: a value per setting in the file, null for each one it leaves out
     * (reset), and no entry for a wrongly typed value, which keeps the current one.
     */
    internal fun parseSettings(json: String): Map<String, Any?>? =
        parseRoot(json)?.let { parseValues(it.getJSONObject("values")) }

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
        val array = root.optJSONArray("personalWords") ?: return emptyList()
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
        val learned = root.optJSONObject(LEARNED) ?: return emptyMap()
        return LearnedVocabulary.storedIn.mapNotNull { key -> (learned.opt(key) as? String)?.let { key to it } }.toMap()
    }

    /**
     * A dictionary whose name is already here is skipped, so importing twice adds nothing. Two of the
     * same name inside the file are two dictionaries: nothing stops the user from importing both.
     */
    private fun importDictionaries(context: Context, root: JSONObject, engine: DictionaryEngine): Int {
        val array = root.optJSONArray("dictionaries") ?: return 0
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
