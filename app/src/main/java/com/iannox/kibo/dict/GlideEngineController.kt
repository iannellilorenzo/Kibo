package com.iannox.kibo.dict

import android.content.Context
import android.util.Log
import com.android.inputmethod.latin.BinaryDictionary
import java.io.File

class GlideEngineController(
    private val context: Context,
    private val personalDict: PersonalDictManager
) {
    private val libFile = File(context.filesDir, "libs/libjni_latinimegoogle.so")
    private var nativeLoaded = false
    private var personalMemoryDict: BinaryDictionary? = null

    fun isNativeAvailable(): Boolean = nativeLoaded

    fun tryLoadNativeLib(): Boolean {
        if (nativeLoaded) return true
        if (!libFile.exists() || libFile.length() == 0L) return false

        return runCatching {
            System.load(libFile.absolutePath)
            nativeLoaded = true
            rebuildPersonalMemoryDict()
            true
        }.getOrElse { ex ->
            Log.w("KiboGlide", "Impossibile caricare libjni_latinimegoogle.so: ${ex.message}")
            nativeLoaded = false
            false
        }
    }

    fun rebuildPersonalMemoryDict(activeLocale: String = "it") {
        if (!nativeLoaded) return
        personalMemoryDict?.close()
        personalMemoryDict = BinaryDictionary.createOnMemory(
            "personal_dict",
            emptyArray(),
            emptyArray()
        )?.also { dict ->
            for (entry in personalDict.entriesForLocale(activeLocale)) {
                dict.addUnigram(
                    word = entry.word,
                    probability = entry.frequency,
                    shortcut = entry.shortcut.ifBlank { null }
                )
            }
        }
    }

    /**
     * Applica il moltiplicatore di priorità linguistica:
     * la lingua attiva sullo spazio mantiene peso pieno (1.0f),
     * le altre lingue abilitate vengono leggermente scontate (0.85f).
     */
    fun weightScoreForLocale(rawScore: Int, candidateLocale: String, activeLocale: String): Float {
        val candLang = candidateLocale.lowercase().take(2)
        val actLang = activeLocale.lowercase().take(2)
        val multiplier = if (candLang == actLang) 1.0f else 0.85f
        return rawScore * multiplier
    }

    fun release() {
        personalMemoryDict?.close()
        personalMemoryDict = null
    }
}