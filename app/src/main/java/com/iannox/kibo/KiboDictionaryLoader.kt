package com.iannox.kibo

import android.content.Context
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

object KiboDictionaryLoader {
    private val initialLoaded = AtomicBoolean(false)

    fun ensureLoadedAsync(context: Context) {
        if (!initialLoaded.compareAndSet(false, true)) return
        reloadAllAsync(context)
    }

    fun reloadAllAsync(context: Context, onComplete: (() -> Unit)? = null) {
        val appCtx = context.applicationContext
        Thread {
            try {
                KrustBridge.nativeClearDictionary()

                if (KiboPrefs.isBaseDictionaryEnabled(appCtx)) {
                    val baseTsv = appCtx.assets.open("kibo_dict.tsv")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    KrustBridge.nativeMergeDictionary(baseTsv)
                }

                val dictDir = KiboPrefs.getDictionariesDir(appCtx)
                for (dict in KiboPrefs.getImportedDictionaries(appCtx)) {
                    if (!dict.enabled) continue
                    val file = File(dictDir, dict.fileName)
                    if (file.exists()) {
                        val content = file.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        KrustBridge.nativeMergeDictionary(content)
                    }
                }

                for ((word, freq) in KiboPrefs.getLearnedWords(appCtx)) {
                    KrustBridge.nativeLearnWord(word, freq)
                }
            } catch (_: Throwable) {
                initialLoaded.set(false)
            } finally {
                onComplete?.invoke()
            }
        }.start()
    }
}