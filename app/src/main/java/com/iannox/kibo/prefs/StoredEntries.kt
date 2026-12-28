package com.iannox.kibo.prefs

import java.util.concurrent.atomic.AtomicLong

// How lists are written as one string: fields apart from each other, and entries of several fields.

internal const val SEP = "\u001F"
internal const val ENTRY_SEP = "\u001E"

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

private val lastId = AtomicLong(System.nanoTime())

internal fun nextId(): Long = lastId.incrementAndGet()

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
