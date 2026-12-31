package com.iannox.kibo.words

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.cleanEntryField
import com.iannox.kibo.prefs.nextId

data class PersonalWord(
    val id: String,
    val word: String,
    val languages: Set<String>,
    val shortcut: String = ""
)

/** The words the user added by hand, each with the shortcut that writes it, if any. */
object PersonalWords {
    private const val KEY = "personal_words_v1"
    private val LIST_SEPARATORS = Regex("[\\s,;]+")

    fun list(context: Context): MutableList<PersonalWord> {
        val raw = KiboPrefs.prefs(context).getString(KEY, null) ?: return mutableListOf()
        val list = ArrayList<PersonalWord>()
        for (chunk in raw.split(ENTRY_SEP)) {
            val parts = chunk.split(SEP, limit = 4)
            if (parts.size < 3 || parts[1].isEmpty()) continue
            list += PersonalWord(parts[0], parts[1], Languages.parseSet(parts[2]), parts.getOrElse(3) { "" }.trim())
        }
        return list
    }

    private fun save(context: Context, list: List<PersonalWord>) {
        if (list.isEmpty()) {
            KiboPrefs.prefs(context).edit().remove(KEY).apply()
            return
        }
        val serialized = list.joinToString(ENTRY_SEP) { p ->
            "${p.id}$SEP${p.word}$SEP${p.languages.joinToString(",")}$SEP${p.shortcut}"
        }
        KiboPrefs.prefs(context).edit().putString(KEY, serialized).apply()
    }

    fun addOrUpdate(
        context: Context,
        rawWord: String,
        languages: Set<String> = Languages.ALL,
        rawShortcut: String = ""
    ): PersonalWord? {
        val clean = cleanEntryField(rawWord)
        if (clean.isEmpty()) return null
        val entry = PersonalWord(
            id = nextId().toString(),
            word = clean,
            languages = languages.ifEmpty { Languages.ALL },
            shortcut = cleanEntryField(rawShortcut)
        )
        synchronized(KiboPrefs) {
            save(context, listOf(entry) + list(context).filterNot { it.word.equals(clean, ignoreCase = true) })
        }
        return entry
    }

    fun delete(context: Context, id: String) {
        synchronized(KiboPrefs) {
            val current = list(context)
            if (current.removeAll { it.id == id }) save(context, current)
        }
    }

    fun matchShortcut(context: Context, typedToken: String, languages: List<String>): PersonalWord? {
        val clean = typedToken.trim()
        if (clean.isEmpty()) return null
        return list(context).firstOrNull {
            it.shortcut.isNotEmpty() && languages.any(it.languages::contains) && it.shortcut.equals(clean, ignoreCase = true)
        }
    }

    fun exportTsv(context: Context): String =
        list(context).joinToString("\n") { entry ->
            val langTag = if (entry.languages.size >= Languages.SUPPORTED.size) "ALL" else entry.languages.joinToString(",")
            "${entry.word}\t${entry.shortcut}\t$langTag"
        }

    /**
     * Reads `word<tab>shortcut<tab>languages` lines, as [exportTsv] writes them, or a plain list.
     * Lines that name no language are for [defaultLanguages].
     */
    internal fun parseList(text: String, defaultLanguages: Set<String>): List<PersonalWord> =
        KiboDictionaryLoader.wordLines(text).mapNotNull { line ->
            val columns = line.split('\t')
            val word = cleanEntryField(if (columns.size > 1) columns[0] else line.split(LIST_SEPARATORS, limit = 2)[0])
            if (word.isEmpty()) return@mapNotNull null
            val languages = columns.getOrNull(2)?.takeIf { it.isNotBlank() }
            PersonalWord(
                id = "",
                word = word,
                languages = if (languages != null) Languages.parseSet(languages) else defaultLanguages,
                shortcut = cleanEntryField(columns.getOrElse(1) { "" })
            )
        }.toList()

    /** Returns how many words were read; those already there take the new languages and shortcut. */
    fun import(context: Context, text: String, defaultLanguages: Set<String>): Int {
        val words = parseList(text, defaultLanguages)
        merge(context, words)
        return words.size
    }

    /** The same for two that say the same. */
    internal fun idOf(word: PersonalWord): String = word.run { listOf(this.word, languages.sorted().joinToString(","), shortcut).joinToString(SEP) }

    /** Those of [words] that would change something [here]: also one that is there with other languages or another shortcut. */
    internal fun newOf(words: List<PersonalWord>, here: List<PersonalWord>): List<PersonalWord> {
        val known = here.mapTo(HashSet()) { it.copy(id = "") }
        return words.filter { it.copy(id = "") !in known }
    }

    /** Puts [incoming] first, in place of the words already here that they repeat. Returns how many are not as they were here. */
    internal fun merge(context: Context, incoming: List<PersonalWord>): Int {
        if (incoming.isEmpty()) return 0
        synchronized(KiboPrefs) {
            val known = HashSet<String>()
            val added = incoming.filter { known.add(it.word.lowercase()) }.map { it.copy(id = nextId().toString()) }
            val here = list(context)
            save(context, added + here.filter { it.word.lowercase() !in known })
            return newOf(added, here).size
        }
    }
}
