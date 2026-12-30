package com.iannox.kibo.words

import android.content.Context
import com.iannox.kibo.DictionaryEngine
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.prefs.nextId
import com.iannox.kibo.ui.orNull
import java.io.File

data class ImportedDictionary(
    val id: String,
    val displayName: String,
    val fileName: String,
    // Binary .dict: -1 until counted (imports older than 0.11.0), 0 if the engine cannot read it.
    val wordCount: Int,
    val enabled: Boolean,
    val languages: Set<String> = Languages.ALL
) {
    /** One of the [KiboDictionary] files. */
    val isKiboDictionary: Boolean get() = fileName.endsWith(".${KiboDictionary.EXTENSION}")
    val isBinaryDict: Boolean get() = fileName.endsWith(".dict", ignoreCase = true) || wordCount < 0
}

/** The dictionary files the user added: a copy of each, and the list of them in the preferences. */
object ImportedDictionaries {
    private const val KEY = "imported_dicts_v2"
    private const val LEGACY_KEY = "imported_dicts_v1"

    fun dir(context: Context): File {
        val dir = File(context.createDeviceProtectedStorageContext().filesDir, "dictionaries")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * The language a dictionary file is for: an AOSP dictionary names it in its header, a plain
     * word list is taken to be for the keyboard's current language.
     */
    fun languageOf(context: Context, bytes: ByteArray): String =
        Languages.supported(KrustBridge.safeBinaryDictionaryLocale(bytes)) ?: LanguageSettings.getActiveLanguage(context)

    fun list(context: Context): MutableList<ImportedDictionary> {
        val sp = KiboPrefs.prefs(context)
        val raw = sp.getString(KEY, null) ?: sp.getString(LEGACY_KEY, null) ?: return mutableListOf()
        val list = ArrayList<ImportedDictionary>()
        val dir = dir(context)
        var dirty = false

        for (chunk in raw.split(ENTRY_SEP)) {
            val parts = chunk.split(SEP)
            if (parts.size < 5 || !File(dir, parts[2]).exists()) {
                dirty = true
                continue
            }
            list += ImportedDictionary(
                id = parts[0],
                displayName = parts[1],
                fileName = parts[2],
                wordCount = parts[3].toIntOrNull() ?: 0,
                enabled = parts[4] == "1",
                languages = Languages.parseSet(parts.getOrNull(5))
            )
        }
        if (dirty || sp.contains(LEGACY_KEY)) {
            save(context, list)
            sp.edit().remove(LEGACY_KEY).apply()
        }
        return list
    }

    private fun save(context: Context, list: List<ImportedDictionary>) {
        if (list.isEmpty()) {
            KiboPrefs.prefs(context).edit().remove(KEY).apply()
            return
        }
        val serialized = list.joinToString(ENTRY_SEP) { d ->
            val langsStr = d.languages.joinToString(",")
            "${d.id}$SEP${d.displayName}$SEP${d.fileName}$SEP${d.wordCount}$SEP${if (d.enabled) "1" else "0"}$SEP$langsStr"
        }
        KiboPrefs.prefs(context).edit().putString(KEY, serialized).apply()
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

    /**
     * Keeps a copy of a dictionary file; null if it holds no words. Off the main thread: it may be large.
     * A [KiboDictionary] is for its own language, and takes the place of the one there was.
     */
    fun import(
        context: Context,
        rawBytes: ByteArray,
        displayName: String,
        languages: Set<String>,
        engine: DictionaryEngine = KrustBridge
    ): ImportedDictionary? = orNull {
        val kibo = KiboDictionary.read(rawBytes)
        // Half a download, or any other zip: read as text, it would be a list of noise.
        if (kibo == null && KiboDictionary.isZip(rawBytes)) return null
        val binary = kibo == null && isBinaryLatinImeDict(displayName, rawBytes)
        val (content, words) = when {
            kibo != null -> rawBytes to KiboDictionaryLoader.wordLines(String(kibo.words)).count()
            binary -> rawBytes to engine.safeCountBinaryDictionary(rawBytes)
            else -> {
                val lines = KiboDictionaryLoader.wordLines(KiboDictionaryLoader.decodeText(rawBytes)).toList()
                lines.joinToString("\n", postfix = "\n").toByteArray() to lines.size
            }
        }
        if (words <= 0) {
            null
        } else {
            // Unique even for several imports in the same millisecond, as a settings restore does.
            val id = nextId().toString()
            val extension = when {
                kibo != null -> KiboDictionary.EXTENSION
                binary -> "dict"
                else -> "txt"
            }
            val entry = ImportedDictionary(
                id = id,
                displayName = cleanEntryField(displayName).ifEmpty { "Dictionary $id" },
                fileName = "dict_$id.$extension",
                wordCount = words,
                enabled = true,
                languages = kibo?.let { setOf(it.language) } ?: languages.ifEmpty { Languages.ALL }
            )
            File(dir(context), entry.fileName).writeBytes(content)
            synchronized(KiboPrefs) {
                val (replaced, others) = list(context).partition { kibo != null && it.isKiboDictionary && it.languages == entry.languages }
                save(context, others + entry)
                replaced.forEach { File(dir(context), it.fileName).delete() }
            }
            entry
        }
    }

    fun setLanguages(context: Context, id: String, languages: Set<String>) =
        update(context, id) { it.copy(languages = languages.ifEmpty { Languages.ALL }) }

    fun setWordCount(context: Context, id: String, wordCount: Int) =
        update(context, id) { it.copy(wordCount = wordCount) }

    fun toggle(context: Context, id: String) = update(context, id) { it.copy(enabled = !it.enabled) }

    private fun update(context: Context, id: String, change: (ImportedDictionary) -> ImportedDictionary) {
        synchronized(KiboPrefs) {
            val current = list(context)
            val updated = current.map { if (it.id == id) change(it) else it }
            if (updated != current) save(context, updated)
        }
    }

    fun delete(context: Context, id: String) {
        synchronized(KiboPrefs) {
            val current = list(context)
            val removed = current.find { it.id == id } ?: return
            File(dir(context), removed.fileName).delete()
            save(context, current - removed)
        }
    }
}
