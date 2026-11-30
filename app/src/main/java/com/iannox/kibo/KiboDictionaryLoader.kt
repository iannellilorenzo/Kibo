package com.iannox.kibo

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

object KiboDictionaryLoader {
    private val loaded = AtomicBoolean(false)

    fun ensureLoadedAsync(context: Context) {
        if (!loaded.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        Thread {
            try {
                val rawTsv = appCtx.assets.open("kibo_dict.tsv")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                KrustBridge.nativeLoadDictionary(rawTsv)

                // Re-apply user-learned words with their accumulated frequency boosts
                for ((word, freq) in KiboPrefs.getLearnedWords(appCtx)) {
                    KrustBridge.nativeLearnWord(word, freq)
                }
            } catch (_: Throwable) {
                loaded.set(false)
            }
        }.start()
    }
}