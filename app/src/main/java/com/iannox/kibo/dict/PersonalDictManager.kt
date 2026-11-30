package com.iannox.kibo.dict

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersonalWordEntry(
    val word: String,
    val shortcut: String = "",
    val locale: String = "ALL", // "ALL", "it", "en", "es"
    val frequency: Int = 250
)

class PersonalDictManager(context: Context) {
    private val storageFile = File(context.filesDir, "personal_dictionary.json")
    private val entries = mutableListOf<PersonalWordEntry>()

    init {
        load()
    }

    fun getAllEntries(): List<PersonalWordEntry> = entries.toList()

    fun upsertEntry(entry: PersonalWordEntry) {
        entries.removeAll { it.word.equals(entry.word, ignoreCase = true) && it.locale == entry.locale }
        entries.add(entry.copy(frequency = entry.frequency.coerceIn(1, 255)))
        save()
    }

    fun removeEntry(word: String, locale: String = "ALL") {
        entries.removeAll { it.word.equals(word, ignoreCase = true) && it.locale == locale }
        save()
    }

    /** Restituisce le voci valide per la lingua attiva (o "ALL") */
    fun entriesForLocale(activeLocale: String): List<PersonalWordEntry> {
        val lang = activeLocale.lowercase().take(2)
        return entries.filter { it.locale == "ALL" || it.locale.equals(lang, ignoreCase = true) }
    }

    /** Espansione scorciatoia stile Gboard: se il testo digitato coincide con una scorciatoia, propone la parola completa */
    fun matchShortcut(typedToken: String, activeLocale: String): PersonalWordEntry? {
        if (typedToken.isBlank()) return null
        return entriesForLocale(activeLocale).firstOrNull {
            it.shortcut.isNotEmpty() && it.shortcut.equals(typedToken, ignoreCase = true)
        }
    }

    /** Esporta in formato testo tab-separato compatibile con Gboard: parola\tscorciatoia\tlingua */
    fun exportTsv(): String = entries.joinToString("\n") { "${it.word}\t${it.shortcut}\t${it.locale}" }

    fun importTsv(content: String) {
        content.lineSequence().forEach { line ->
            val parts = line.split("\t")
            val word = parts.getOrNull(0)?.trim().orEmpty()
            if (word.isNotEmpty()) {
                val shortcut = parts.getOrNull(1)?.trim().orEmpty()
                val locale = parts.getOrNull(2)?.trim()?.ifEmpty { "ALL" } ?: "ALL"
                upsertEntry(PersonalWordEntry(word = word, shortcut = shortcut, locale = locale, frequency = 250))
            }
        }
    }

    private fun load() {
        if (!storageFile.exists()) return
        runCatching {
            val arr = JSONArray(storageFile.readText())
            entries.clear()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                entries.add(
                    PersonalWordEntry(
                        word = obj.optString("word"),
                        shortcut = obj.optString("shortcut"),
                        locale = obj.optString("locale", "ALL"),
                        frequency = obj.optInt("frequency", 250)
                    )
                )
            }
        }
    }

    private fun save() {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("word", e.word)
                    put("shortcut", e.shortcut)
                    put("locale", e.locale)
                    put("frequency", e.frequency)
                }
            )
        }
        storageFile.writeText(arr.toString())
    }
}