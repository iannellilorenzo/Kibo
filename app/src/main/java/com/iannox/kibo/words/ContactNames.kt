package com.iannox.kibo.words

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import com.iannox.kibo.ui.offMainThread
import com.iannox.kibo.ui.orNull

/** The names of the phone's contacts, to suggest and to leave as typed. Read again at every load, and stored nowhere. */
internal object ContactNames {
    const val PERMISSION = Manifest.permission.READ_CONTACTS

    private const val CHECK_EVERY_MS = 60 * 60_000L
    private const val MIN_CHARS = 3
    private const val MAX_NAMES = 5_000

    /** What the engine was last given. */
    @Volatile
    private var given = emptySet<String>()
    private var checkedAtMs = 0L

    fun canRead(context: Context): Boolean = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** For the load under way. Not for the main thread. */
    fun give(context: Context): Set<String> = read(context).orEmpty().also { given = it }

    /** Has the words loaded again if there are other names than those given, now and then. */
    fun reloadIfChanged(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (!isAvailable(context) || checkedAtMs != 0L && now - checkedAtMs < CHECK_EVERY_MS) return
        checkedAtMs = now
        offMainThread({ read(context) }) { names ->
            if (names != null && names != given) KiboDictionaryLoader.reloadAllAsync(context)
        }
    }

    /** Until the phone is unlocked for the first time its contacts are out of reach. */
    private fun isAvailable(context: Context) = LanguageSettings.CONTACT_NAMES.get(context) && canRead(context) &&
        context.getSystemService(UserManager::class.java).isUserUnlocked

    private fun read(context: Context): Set<String>? {
        if (!isAvailable(context)) return emptySet()
        val columns = arrayOf(StructuredName.GIVEN_NAME, StructuredName.MIDDLE_NAME, StructuredName.FAMILY_NAME)
        val names = ArrayList<String>()
        return orNull {
            context.contentResolver
                .query(Data.CONTENT_URI, columns, "${Data.MIMETYPE} = ?", arrayOf(StructuredName.CONTENT_ITEM_TYPE), null)
                ?.use { found -> while (found.moveToNext()) columns.indices.mapNotNullTo(names, found::getString) }
                ?.let { wordsOf(names.asSequence()) }
        }
    }

    /** Each word of the [names] once, with the capital it may lack. What is no name, as "Mario2" or an emoji, is left out. */
    internal fun wordsOf(names: Sequence<String>): Set<String> = names
        .flatMap { it.splitToSequence(' ', '.', ',', '/', '(', ')', '\u00a0') }
        .filter { word -> word.length >= MIN_CHARS && word.first().isLetter() && word.all { it.isLetter() || it in "'\u2019-" } }
        .map { word ->
            val isShouted = word.length > MIN_CHARS && word.none(Char::isLowerCase)
            (if (isShouted) word.lowercase() else word).replaceFirstChar(Char::uppercaseChar)
        }
        .take(MAX_NAMES).toSet()
}
