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

/** One of the things a backup would add, known by its [id] among those of its part: by [name], or by the [picture] it is. */
internal class BackupItem(
    val id: String,
    val name: String,
    /** How many templates it stands for, which come along or stay out all together. */
    val templates: Int = 0,
    /** Read as it is asked for. */
    val picture: (() -> ByteArray?)? = null
) {
    companion object {
        /** As many pictures of a part as the memory holds: the others go by their number. */
        const val MAX_PICTURES = 60
    }
}

/** The settings file: written by one phone, read by another. */
object SettingsBackup {
    private const val FORMAT = "kibo-settings"
    private const val LEFT_OUT = "leftOut"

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

    /**
     * Every setting the user changed, as JSON; untouched ones keep following future defaults.
     * The other parts ride along only when asked for, of the pinned clips those the user chose. What is [leftOut] of each
     * does not: a setting by its key, anything else by its [BackupItem.id] among [itemsHere].
     */
    fun export(context: Context, also: Set<Part>, leftOut: Map<Part, Set<String>> = emptyMap()): String {
        val root = JSONObject().put("format", FORMAT).put("version", 2)
        for (part in Part.entries) if (part == Part.SETTINGS || part in also) root.putOpt(part.key, contentOf(context, part, leftOut[part].orEmpty()))
        // Or else they would be put back to how Kibo came, as any other the file is without. With none of them wanted, no other is either.
        leftOut[Part.SETTINGS]?.takeIf { it.isNotEmpty() }?.let { out ->
            val isAll = out.containsAll(changedHere(context).keys)
            root.put(LEFT_OUT, JSONArray(if (isAll) KiboPrefs.portableSettings().keys else out))
        }
        return root.toString(2)
    }

    /** How many characters [part] takes in a file without what is [leftOut], 0 if there is nothing of it. Not for the main thread. */
    fun sizeOf(context: Context, part: Part, leftOut: Set<String> = emptySet()): Int = sizeOf(contentOf(context, part, leftOut))

    private fun sizeOf(content: Any?): Int = when (content) {
        is JSONObject -> if (content.length() == 0) 0 else content.toString(2).length
        is JSONArray -> if (content.length() == 0) 0 else content.toString(2).length
        else -> 0
    }

    private fun contentOf(context: Context, part: Part, leftOut: Set<String>): Any? {
        val content = when (part) {
            Part.SETTINGS -> settings(context)
            Part.PERSONAL_WORDS -> personalWords(context)
            Part.DICTIONARIES -> dictionaries(context)
            Part.LEARNED -> stored(context, LearnedVocabulary.storedIn)
            Part.CLIPS -> ClipBackup.export(context)
            Part.PICTURES -> PicturesBackup.export(context)
            Part.FONTS -> FontsBackup.export(context, leftOut)
            Part.STICKERS -> StickersBackup.export(context, leftOut)
        }
        return without(part, content, leftOut)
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
     * learned words, clips, pictures, fonts and stickers are added to the ones already here. Of each part, what is
     * [leftOut] stays as it is here: a setting by its key, anything else by its [BackupItem.id].
     */
    fun import(
        context: Context,
        json: String,
        dictionaries: DictionaryEngine = KrustBridge,
        learning: LearningEngine = KrustBridge,
        parts: Set<Part> = Part.entries.toSet(),
        leftOut: Map<Part, Set<String>> = emptyMap(),
        keepSticker: (ByteArray) -> String? = { Stickers.restore(context, it) },
        isPicture: (ByteArray) -> Boolean = PicturesBackup::isPicture
    ): Result? {
        val root = parseRoot(json)?.also { leaveOut(context, it, leftOut) } ?: return null
        val parsed = if (Part.SETTINGS in parts) parseValues(root) else emptyMap()
        val themes = if (OwnThemes.KEY in parsed) parsed[OwnThemes.KEY] as? String else OwnThemes.stored(context)
        // Before the settings, which have the keyboard look for them.
        val pictures = root.optJSONObject(Part.PICTURES.key)?.takeIf { Part.PICTURES in parts }
            ?.let { PicturesBackup.import(context, it, OwnThemes.photosIn(themes), isPicture) } ?: 0
        val fonts = root.optJSONArray(Part.FONTS.key)?.takeIf { Part.FONTS in parts }
            ?.let { FontsBackup.import(it) { number, font -> orNull { KeyFonts.restore(context, number, font) } == true } } ?: 0
        // After the fonts, which the templates are written in.
        val stickers = root.optJSONObject(Part.STICKERS.key)?.takeIf { Part.STICKERS in parts }
            ?.let { StickersBackup.import(context, it, leftOut[Part.STICKERS].orEmpty(), keepSticker) }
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
            (parsed - leftOut[Part.SETTINGS].orEmpty()).values.count { it != null },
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
        val settings = parseValues(root)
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

    /** The settings that are not as Kibo came, with what each is. */
    internal fun changedHere(context: Context): Map<String, Any?> {
        val defaults = defaults()
        val portable = KiboPrefs.portableSettings()
        return KiboPrefs.prefs(context).all.filter { (key, value) -> key in portable && value != defaults[key] }
    }

    private fun defaults(): Map<String, Any?> =
        KiboPrefs.areas.flatMap { it.settings }.associate { it.key to it.default } + SettingsGroup.lockKeys.associateWith { false }

    private fun changesTo(context: Context, settings: Map<String, Any?>): Map<String, Any?> {
        val stored = KiboPrefs.prefs(context).all
        // One put back by hand is stored as it came.
        val defaults = defaults()
        // Two of them may be one icon.
        fun meaning(key: String, value: Any?) =
            if (key == ScreenSettings.KEY_APP_ICON) AppIcon.entries.find { it.alias == value }?.offered else value ?: defaults[key]
        fun changes(key: String, value: Any?) = meaning(key, value) != meaning(key, stored[key])
        // Kibo notes down the icon by itself: a file without it leaves the one there is.
        return settings.filter { (key, value) -> changes(key, value) && (value != null || key != ScreenSettings.KEY_APP_ICON) }
    }

    private fun newDictionaries(context: Context, root: JSONObject): List<String> {
        val here = ImportedDictionaries.list(context).mapTo(HashSet()) { it.displayName }
        return objects(root, Part.DICTIONARIES).map { it.optString("name") }.filter { it !in here }
    }

    private fun newLearned(context: Context, root: JSONObject): Set<String> =
        LearnedVocabulary.wordsIn(parseLearned(root)) - LearnedWords.words(context).keys

    private fun itemOf(word: PersonalWord) =
        BackupItem(PersonalWords.idOf(word), if (word.shortcut.isEmpty()) word.word else "${word.word}  ·  ${word.shortcut}")

    /**
     * What a new file could have of [part], but for the stickers in the folders [without]; of the settings see [changedHere],
     * and the clips are chosen for good. Not for the main thread.
     */
    internal fun itemsHere(context: Context, part: Part, without: Set<Int> = emptySet()): List<BackupItem> = when (part) {
        Part.SETTINGS, Part.CLIPS -> emptyList()
        Part.PERSONAL_WORDS -> PersonalWords.list(context).map(::itemOf)
        Part.DICTIONARIES -> ImportedDictionaries.list(context).map { BackupItem(it.displayName, it.displayName) }
        Part.LEARNED -> LearnedWords.words(context).keys.sorted().map { BackupItem(it, it) }
        Part.PICTURES -> PicturesBackup.itemsHere(context)
        Part.FONTS -> FontsBackup.itemsHere(context)
        Part.STICKERS -> StickersBackup.itemsHere(context, without)
    }

    /** What the [part] of a file from [export] has that is not here yet; of the settings see [changesIn]. Not for the main thread. */
    internal fun newIn(context: Context, json: String, part: Part): List<BackupItem> {
        val root = parseRoot(json) ?: return emptyList()
        return when (part) {
            Part.SETTINGS -> emptyList()
            Part.PERSONAL_WORDS -> PersonalWords.newOf(parsePersonalWords(root), PersonalWords.list(context)).map(::itemOf)
            Part.DICTIONARIES -> newDictionaries(context, root).map { BackupItem(it, it) }
            Part.LEARNED -> newLearned(context, root).sorted().map { BackupItem(it, it) }
            Part.CLIPS -> root.optJSONObject(part.key)?.let { ClipBackup.newOf(context, it) }.orEmpty()
            Part.PICTURES -> root.optJSONObject(part.key)?.let { PicturesBackup.newOf(context, it) }.orEmpty()
            Part.FONTS -> root.optJSONArray(part.key)?.let { FontsBackup.newOf(context, it) }.orEmpty()
            Part.STICKERS -> {
                val saved = root.optJSONObject(part.key) ?: return emptyList()
                val stickers = ArrayList<BackupItem>()
                val (_, templates) = StickersBackup.findNew(context, saved) { new ->
                    val picture = { new }.takeIf { stickers.size < BackupItem.MAX_PICTURES }
                    stickers += BackupItem(StickersBackup.idOf(new), "", picture = picture)
                } ?: return emptyList()
                if (templates > 0) stickers += BackupItem(StickersBackup.TEMPLATES_ID, "", templates)
                stickers
            }
        }
    }

    /** Takes what is [leftOut] away from the file in [root], but for the stickers. A setting left out is as it is here. */
    private fun leaveOut(context: Context, root: JSONObject, leftOut: Map<Part, Set<String>>) {
        for ((part, ids) in leftOut) when (part) {
            Part.SETTINGS -> {
                val values = root.getJSONObject(part.key)
                val stored = KiboPrefs.prefs(context).all
                // Putting null takes it away: it had never been changed here.
                for (key in ids) values.put(key, stored[key])
            }
            Part.STICKERS -> {}
            else -> root.put(part.key, without(part, root.opt(part.key), ids))
        }
    }

    /** The [content] of a [part] without the things known by these [ids], but for the stickers; null if nothing is left. */
    private fun without(part: Part, content: Any?, ids: Set<String>): Any? {
        if (ids.isEmpty() || content == null) return content
        fun listWithout(idOf: (JSONObject) -> String?) = JSONArray(objects(content as? JSONArray).filter { idOf(it) !in ids }).takeIf { it.length() > 0 }
        return when (part) {
            Part.SETTINGS -> (content as JSONObject).apply { ids.forEach(::remove) }
            Part.PERSONAL_WORDS -> listWithout { saved -> personalWord(saved)?.let(PersonalWords::idOf) }
            Part.DICTIONARIES -> listWithout { it.optString("name") }
            // Without any of its words, what was removed or held is not wanted either.
            Part.LEARNED -> LearnedWords.without(learnedIn(content as? JSONObject), ids)
                .takeIf { LearnedVocabulary.wordsIn(it).isNotEmpty() }?.let(::JSONObject)
            Part.CLIPS -> (content as? JSONObject)?.let { ClipBackup.without(it, ids) }
            Part.PICTURES -> (content as? JSONObject)?.let { PicturesBackup.without(it, ids) }
            Part.FONTS -> listWithout(FontsBackup::idOf)
            Part.STICKERS -> content
        }
    }

    private fun objects(root: JSONObject, part: Part): List<JSONObject> = objects(root.optJSONArray(part.key))

    private fun objects(array: JSONArray?): List<JSONObject> = array?.run { (0 until length()).mapNotNull(::optJSONObject) }.orEmpty()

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
     * (reset), and no entry for one the user left out or of the wrong type, which keep the current one.
     */
    internal fun parseSettings(json: String): Map<String, Any?>? =
        parseRoot(json)?.let(::parseValues)

    private fun parseValues(root: JSONObject): Map<String, Any?> {
        val values = root.getJSONObject(Part.SETTINGS.key)
        val leftOut = root.optJSONArray(LEFT_OUT)?.let { array -> (0 until array.length()).mapTo(HashSet()) { array.optString(it) } }.orEmpty()
        val parsed = HashMap<String, Any?>()
        for ((key, type) in KiboPrefs.portableSettings()) {
            if (key in leftOut) continue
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

    private fun parsePersonalWords(root: JSONObject): List<PersonalWord> = objects(root, Part.PERSONAL_WORDS).mapNotNull(::personalWord)

    private fun personalWord(saved: JSONObject): PersonalWord? {
        val word = cleanEntryField(saved.optString("word")).ifEmpty { return null }
        return PersonalWord(
            id = "",
            word = word,
            languages = Languages.parseSet(saved.optString("languages")),
            shortcut = cleanEntryField(saved.optString("shortcut"))
        )
    }

    internal fun parseLearned(json: String): Map<String, String> = parseRoot(json)?.let(::parseLearned).orEmpty()

    private fun parseLearned(root: JSONObject): Map<String, String> = learnedIn(root.optJSONObject(Part.LEARNED.key))

    private fun learnedIn(saved: JSONObject?): Map<String, String> =
        LearnedVocabulary.storedIn.mapNotNull { key -> (saved?.opt(key) as? String)?.let { key to it } }.toMap()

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
