package com.iannox.kibo.learning

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SEP
import com.iannox.kibo.prefs.parseCounts
import com.iannox.kibo.prefs.serializeCounts
import com.iannox.kibo.words.LanguageSettings

/** A [WritingTrust] saved under [prefKey], counting each typing language on its own. */
internal class TrustStore(val prefKey: String) {
    private var cache: WritingTrust? = null

    private fun trust(context: Context): WritingTrust =
        cache ?: WritingTrust(parseCounts(KiboPrefs.prefs(context).getString(prefKey, null))).also { cache = it }

    private fun key(context: Context, what: String) = LanguageSettings.getActiveLanguage(context) + SEP + what.lowercase()

    @Synchronized
    fun mayWrite(context: Context, what: String): Boolean = trust(context).mayWrite(key(context, what))

    /** Kibo wrote [what], or the user picked it. */
    @Synchronized
    fun onWritten(context: Context, what: String) {
        if (trust(context).onWritten(key(context, what))) save(context)
    }

    /** True when from now on Kibo no longer writes [what]. */
    @Synchronized
    fun onUndone(context: Context, what: String): Boolean =
        trust(context).onUndone(key(context, what)).also { save(context) }

    /** What is held back in any language, the latest first. */
    @Synchronized
    fun held(context: Context): List<String> = trust(context).held.map { it.substringAfter(SEP) }.reversed().distinct()

    @Synchronized
    fun restore(context: Context, what: String) {
        val restored = what.lowercase()
        trust(context).forget { it.substringAfter(SEP) == restored }
        save(context)
    }

    /** Adds what another phone [saved] under [prefKey]. */
    @Synchronized
    fun merge(context: Context, saved: String) {
        trust(context).merge(parseCounts(saved))
        save(context)
    }

    @Synchronized
    fun clear(context: Context) {
        cache = null
        KiboPrefs.prefs(context).edit().remove(prefKey).apply()
    }

    private fun save(context: Context) =
        KiboPrefs.prefs(context).edit().putString(prefKey, serializeCounts(trust(context).entries)).apply()

    companion object {
        /** The words autocorrect may write unasked, rather than only suggest. */
        val corrections = TrustStore("correction_doubts")
    }
}
