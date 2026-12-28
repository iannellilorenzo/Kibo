package com.iannox.kibo.writing

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.ui.AppLanguage
import com.iannox.kibo.words.LanguageSettings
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

    /** Leaves [service] for that keyboard or, with none, for where to get one. */
    fun start(service: InputMethodService) {
        val voice = find(service, LanguageSettings.getActiveLanguage(service))
        if (voice != null) {
            service.switchInputMethod(voice.imeId, voice.subtype)
            return
        }
        Toast.makeText(service, AppLanguage.localize(service).getString(R.string.voice_none), Toast.LENGTH_LONG).show()
        service.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * An app the user installed for it before the phone's own, which is on by default; then the
     * language being written, even where only others are switched on.
     */
    internal fun best(voices: List<Voice>, language: String): Voice? =
        voices.minWithOrNull(compareBy({ it.preinstalled }, { it.language != language }, { !it.enabled }))

    private const val VOICE_MODE = "voice"
}
