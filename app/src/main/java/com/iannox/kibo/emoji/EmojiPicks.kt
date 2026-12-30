package com.iannox.kibo.emoji

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP

/** What was picked lately among the emoji each of the [EmojiWords] calls, for the one the user goes for to come first. */
internal object EmojiPicks {
    /** Enough to tell a habit, and few enough for a new one to take its place. */
    private const val REMEMBERED = 10
    private const val MAX_WORDS = 100
    private const val KEY = "emoji_picks"

    /** [emoji], those [word] calls, the most picked first. Those picked as often stay in the order the user gave them. */
    fun sorted(context: Context, word: String, emoji: List<String>): List<String> {
        if (!EmojiSettings.EMOJI_PICKED_FIRST.get(context)) return emoji
        val picked = all(context)[word] ?: return emoji
        return emoji.sortedByDescending { one -> picked.count { it == one } }
    }

    @Synchronized
    fun record(context: Context, word: String, emoji: String) {
        if (Incognito.isOn(context) || !EmojiSettings.EMOJI_PICKED_FIRST.get(context)) return
        val all = all(context)
        val picked = (listOf(emoji) + all[word].orEmpty()).take(REMEMBERED)
        val latestFirst = (listOf(word to picked) + (all - word).toList()).take(MAX_WORDS)
        KiboPrefs.prefs(context).edit()
            .putString(KEY, latestFirst.joinToString(ENTRY_SEP) { (called, some) -> (listOf(called) + some).joinToString(SEP) })
            .apply()
    }

    fun forget(context: Context) = KiboPrefs.prefs(context).edit().remove(KEY).apply()

    /** The latest first, words and emoji alike. */
    private fun all(context: Context): Map<String, List<String>> =
        KiboPrefs.prefs(context).getString(KEY, null).orEmpty().split(ENTRY_SEP).map { it.split(SEP) }
            .filter { it.size > 1 }.associate { it[0] to it.drop(1) }
}
