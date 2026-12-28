package com.iannox.kibo.writing

import android.content.Context
import android.content.pm.ApplicationInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.iannox.kibo.words.Languages

/**
 * The voice keyboard dictation is handed to, which switches back to Kibo when it is done. It does the
 * listening, so Kibo needs no microphone permission.
 */
internal object VoiceTyping {
    data class Voice(
        val imeId: String,
        val subtype: InputMethodSubtype?,
        val language: String?,
        val preinstalled: Boolean,
        val enabled: Boolean
    )

    fun find(context: Context, language: String): Voice? {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return null
        val voices = imm.enabledInputMethodList.filter { it.packageName != context.packageName }.flatMap { ime ->
            val enabled = imm.getEnabledInputMethodSubtypeList(ime, true)
            (0 until ime.subtypeCount).map(ime::getSubtypeAt).filter { it.mode == VOICE_MODE }.map { subtype ->
                Voice(
                    imeId = ime.id,
                    subtype = subtype,
                    language = Languages.supported(subtype.languageTag) ?: @Suppress("DEPRECATION") Languages.supported(subtype.locale),
                    preinstalled = ime.serviceInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    enabled = subtype in enabled
                )
            }
        }
        return best(voices, language)
    }

    /**
     * An app the user installed for it before the phone's own, which is on by default; then the
     * language being written, even where only others are switched on.
     */
    internal fun best(voices: List<Voice>, language: String): Voice? =
        voices.minWithOrNull(compareBy({ it.preinstalled }, { it.language != language }, { !it.enabled }))

    private const val VOICE_MODE = "voice"
}
