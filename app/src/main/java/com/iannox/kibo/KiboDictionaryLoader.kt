package com.iannox.kibo

import android.content.Context
import android.util.Log
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object KiboDictionaryLoader {
    private val BUNDLED_WORDS = mapOf(
        "kibo_it.tsv" to KrustBridge.LANG_MASK_IT,
        "kibo_en.tsv" to KrustBridge.LANG_MASK_EN
    )

    private val initialLoaded = AtomicBoolean(false)
    private val loaderExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kibo-dict-loader").apply { isDaemon = true }
    }

    fun ensureLoadedAsync(context: Context) {
        if (!initialLoaded.compareAndSet(false, true)) return
        reloadAllAsync(context)
    }

    /** Runs [block] off the main thread once the load queued before it is done. */
    fun runAfterLoad(block: () -> Unit) = loaderExecutor.execute(block)

    fun readFileTolerant(file: File): String {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) return ""
        val charset: Charset = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return decoder.decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
            .removePrefix("\uFEFF")
    }

    fun reloadAllAsync(context: Context, onComplete: (() -> Unit)? = null) {
        val appCtx = context.applicationContext
        loaderExecutor.execute {
            try {
                applySettings(appCtx)
                KrustBridge.safeBeginLoad()

                if (KiboPrefs.BASE_DICT_ENABLED.get(appCtx)) {
                    for ((asset, langMask) in BUNDLED_WORDS) {
                        val words = appCtx.assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        KrustBridge.safeMergeDictionary(words, langMask)
                    }
                }

                val dictDir = KiboPrefs.getDictionariesDir(appCtx)
                for (dict in KiboPrefs.getImportedDictionaries(appCtx)) {
                    if (!dict.enabled) continue
                    val file = File(dictDir, dict.fileName)
                    if (!file.exists()) continue
                    val langMask = KiboPrefs.languagesToMask(dict.languages)
                    if (dict.isBinaryDict) {
                        val words = KrustBridge.safeMergeBinaryDictionary(file.readBytes(), langMask)
                        KiboPrefs.setImportedDictionaryWordCount(appCtx, dict.id, words.coerceAtLeast(0))
                    } else {
                        val content = readFileTolerant(file)
                        if (content.isNotEmpty()) KrustBridge.safeMergeDictionary(content, langMask)
                    }
                }

                // A word learned between reading them and the switch would only reach the words being
                // replaced: learning waits for this last, short part.
                synchronized(KiboPrefs) {
                    mergeUserWords(appCtx)
                    KrustBridge.safeCommitLoad()
                }
            } catch (e: Throwable) {
                Log.w("KiboDictionaryLoader", "load failed, keeping the words in use", e)
                initialLoaded.set(false)
            } finally {
                KrustBridge.safeEndLoad()
                onComplete?.invoke()
            }
        }
    }

    /** What the engine in use follows at once, dictionaries loaded or not. */
    private fun applySettings(context: Context) = synchronized(KiboPrefs) {
        KrustBridge.safeSetActiveLanguageMask(KiboPrefs.languageToMask(KiboPrefs.getActiveLanguage(context)))
        KrustBridge.safeSetBlockedWords(KiboPrefs.getBlockedWords(context))
        KrustBridge.safeSetSplitWords(KiboPrefs.SPLIT_WORDS.get(context))
        KrustBridge.safeSetGlideCalibration(KiboPrefs.getGlideCalibration(context))
    }

    private fun mergeUserWords(context: Context) {
        // Each learned word only joins the languages it was written in.
        KiboPrefs.getLearnedWords(context).entries
            .filter { it.value.confirmed }
            .groupBy { KiboPrefs.languagesToMask(it.value.languages) }
            .forEach { (mask, words) ->
                val learnedTsv = buildString(words.size * 16) {
                    for ((word, learned) in words) {
                        append(word).append('\t').append(learned.freq).append('\n')
                    }
                }
                KrustBridge.safeMergeLearnedWords(learnedTsv, mask)
            }
        for (personal in KiboPrefs.getPersonalWords(context)) {
            KrustBridge.safeAddPersonalWord(personal.word, KiboPrefs.languagesToMask(personal.languages))
        }
        KrustBridge.safeLoadWordHistory(KiboPrefs.getWordHistoryTsv(context))
    }
}