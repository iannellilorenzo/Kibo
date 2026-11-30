package com.iannox.kibo.dict

import android.content.Context
import android.util.Log
import com.android.inputmethod.latin.BinaryDictionary
import com.iannox.kibo.KiboPrefs

class GlideEngineController(
    private val context: Context
) {
    private var nativeLoaded = false
    private var personalMemoryDict: BinaryDictionary? = null

    fun isNativeAvailable(): Boolean = nativeLoaded

    fun tryLoadNativeLib(): Boolean {
        if (nativeLoaded) return true
        val libFile = KiboPrefs.getGlideNativeLibFile(context)
        if (!libFile.exists() || libFile.length() == 0L) return false

        return runCatching {
            System.load(libFile.absolutePath)
            nativeLoaded = true
            rebuildPersonalMemoryDict(KiboPrefs.getActiveLanguage(context))
            true
        }.getOrElse { ex ->
            Log.w("KiboGlide", "Impossibile caricare libjni_latinimegoogle.so: ${ex.message}")
            nativeLoaded = false
            false
        }
    }

    fun rebuildPersonalMemoryDict(activeLocale: String = KiboPrefs.getActiveLanguage(context)) {
        if (!nativeLoaded) return
        val normalizedLang = KiboPrefs.normalizeLangCode(activeLocale)
        personalMemoryDict?.close()
        personalMemoryDict = BinaryDictionary.createOnMemory(
            "personal_dict",
            emptyArray(),
            emptyArray()
        )?.also { dict ->
            for (entry in KiboPrefs.getPersonalWords(context)) {
                if (normalizedLang in entry.languages) {
                    dict.addUnigram(
                        word = entry.word,
                        probability = 250,
                        shortcut = entry.shortcut.ifBlank { null }
                    )
                }
            }
        }
    }

    fun weightScoreForLocale(rawScore: Int, candidateLocale: String, activeLocale: String): Float {
        val candLang = KiboPrefs.normalizeLangCode(candidateLocale)
        val actLang = KiboPrefs.normalizeLangCode(activeLocale)
        val multiplier = if (candLang == actLang) 1.0f else 0.85f
        return rawScore * multiplier
    }

    fun release() {
        personalMemoryDict?.close()
        personalMemoryDict = null
    }
}