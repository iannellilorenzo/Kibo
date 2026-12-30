package com.iannox.kibo.words

import android.content.Context
import android.util.Log
import com.iannox.kibo.DictionaryEngine
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.learning.LearnedWords
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.writing.WritingSettings
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object KiboDictionaryLoader {
    private const val TAG = "KiboDictionaryLoader"
    private val BUNDLED_WORDS = mapOf(
        "kibo_it.tsv" to KrustBridge.LANG_MASK_IT,
        "kibo_en.tsv" to KrustBridge.LANG_MASK_EN
    )

    /** Only for a language with no full dictionary imported: such a dictionary lists these too. */
    private val COMMON_WORDS = mapOf(
        "common_it.tsv" to KrustBridge.LANG_MASK_IT,
        "common_en.tsv" to KrustBridge.LANG_MASK_EN
    )

    /** Which words go together, which few imported dictionaries know. */
    private val WORD_PAIRS = mapOf(
        "pairs_it.tsv" to KrustBridge.LANG_MASK_IT,
        "pairs_en.tsv" to KrustBridge.LANG_MASK_EN
    )

    /** Which words follow another most, to suggest them once it is written. */
    private val NEXT_WORDS = mapOf(
        "next_it.tsv" to KrustBridge.LANG_MASK_IT,
        "next_en.tsv" to KrustBridge.LANG_MASK_EN
    )

    /** Words one imported dictionary must hold for its languages to do without [COMMON_WORDS]: a short list only adds to them. */
    private const val FULL_DICTIONARY_WORDS = 10_000

    /** What the engine answers for a file it cannot read. */
    private const val UNREADABLE = -1

    private val initialLoaded = AtomicBoolean(false)
    private val loaderExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kibo-dict-loader").apply { isDaemon = true }
    }

    /** File names of the dictionaries the last load had to leave out. */
    @Volatile
    var leftOut: Set<String> = emptySet()
        private set

    /** False until the first load is over, well or badly: the engine knows no word before. */
    @Volatile
    var firstLoadOver = false
        private set

    fun ensureLoadedAsync(context: Context) {
        if (!initialLoaded.compareAndSet(false, true)) return
        reloadAllAsync(context)
    }

    /** Runs [block] off the main thread once the load queued before it is done. */
    fun runAfterLoad(block: () -> Unit) = loaderExecutor.execute(block)

    /** The text of a file from anywhere: UTF-8, or UTF-16 with its mark; what cannot be read is replaced. */
    internal fun decodeText(bytes: ByteArray): String {
        val charset = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    /** The lines of a word list that hold words: neither blank nor comments. */
    internal fun wordLines(text: String): Sequence<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    fun reloadAllAsync(context: Context, onComplete: (() -> Unit)? = null) {
        val appCtx = context.applicationContext
        loaderExecutor.execute {
            try {
                applySettings(appCtx)
                leftOut = mergeDictionaries(appCtx, KrustBridge, appCtx.assets::open)
                // Before the learned words, whose spellings do not tell a name from a word.
                KrustBridge.safeMergeContactNames(ContactNames.give(appCtx).joinToString("\n"))

                // A word learned between reading them and the switch would only reach the words being
                // replaced: learning waits for this last, short part.
                synchronized(KiboPrefs) {
                    mergeUserWords(appCtx)
                    KrustBridge.safeCommitLoad()
                }
            } catch (e: Throwable) {
                Log.w(TAG, "load failed, keeping the words in use", e)
                initialLoaded.set(false)
            } finally {
                KrustBridge.safeEndLoad()
                firstLoadOver = true
                onComplete?.invoke()
            }
        }
    }

    /** Begins a load with every dictionary in use; returns the file names of those it had to leave out. */
    internal fun mergeDictionaries(
        context: Context,
        engine: DictionaryEngine,
        openAsset: (String) -> InputStream
    ): Set<String> {
        // One dictionary must not cost the words of all the others: start over without it.
        val broken = HashSet<String>()
        do engine.safeBeginLoad() while (!Merge(broken, context, engine, openAsset).all())
        return broken
    }

    /** Merges all but the [broken] ones, adding those that fail. */
    private class Merge(
        private val broken: MutableSet<String>,
        private val context: Context,
        private val engine: DictionaryEngine,
        private val openAsset: (String) -> InputStream
    ) {
        /** The languages an imported dictionary has all the words of. */
        private var covered = 0

        /** False if one made the engine drop the load, as with the ones below. */
        fun all(): Boolean {
            val builtIn = LanguageSettings.BASE_DICT_ENABLED.get(context)
            if (builtIn && !assets(BUNDLED_WORDS, engine::safeMergeVocabulary)) return false
            if (!ImportedDictionaries.list(context).filter { it.enabled && it.fileName !in broken }.all(::imported)) return false
            if (!builtIn) return true
            return assets(COMMON_WORDS.filterValues { it and covered == 0 }, engine::safeMergeVocabulary) &&
                assets(WORD_PAIRS, engine::safeMergePairs) &&
                assets(NEXT_WORDS, engine::safeMergeNextWords)
        }

        private fun assets(assets: Map<String, Int>, merge: (ByteArray, Int) -> Int): Boolean {
            for ((asset, langMask) in assets) {
                if (asset in broken) continue
                val words = openAsset(asset).use { it.readBytes() }
                if (merge(words, langMask) == KrustBridge.LOAD_LOST) {
                    Log.w(TAG, "$asset made the engine fail")
                    broken += asset
                    return false
                }
            }
            return true
        }

        private fun imported(dict: ImportedDictionary): Boolean {
            val bytes = try {
                File(ImportedDictionaries.dir(context), dict.fileName).readBytes()
            } catch (e: IOException) {
                Log.w(TAG, "skipping ${dict.fileName}", e)
                broken += dict.fileName
                return true
            }
            val langMask = Languages.mask(dict.languages)
            val words = when {
                dict.isKiboDictionary -> KiboDictionary.read(bytes)?.let { merge(it, langMask) } ?: UNREADABLE
                dict.isBinaryDict -> engine.safeMergeBinaryDictionary(bytes, langMask).also {
                    ImportedDictionaries.setWordCount(context, dict.id, it.coerceAtLeast(0))
                }
                else -> engine.safeMergeDictionary(decodeText(bytes), langMask)
            }
            if (words < 0) {
                Log.w(TAG, "${dict.fileName} could not be loaded: $words")
                broken += dict.fileName
            } else if (maxOf(words, dict.wordCount) >= FULL_DICTIONARY_WORDS) {
                covered = covered or langMask
            }
            return words != KrustBridge.LOAD_LOST
        }

        private fun merge(dict: KiboDictionary, langMask: Int): Int {
            val words = engine.safeMergeVocabulary(dict.words, langMask)
            if (words < 0) return words
            val pairs = engine.safeMergePairs(dict.pairs, langMask)
            if (pairs < 0) return pairs
            return engine.safeMergeNextWords(dict.nextWords, langMask)
        }
    }

    /** What the engine in use follows at once, dictionaries loaded or not. */
    private fun applySettings(context: Context) = synchronized(KiboPrefs) {
        LanguageSettings.syncLanguages(context)
        KrustBridge.safeSetBlockedWords(LearnedWords.blocked(context))
        KrustBridge.safeSetSplitWords(WritingSettings.SPLIT_WORDS.get(context))
        KrustBridge.safeSetGlideCalibration(LearningSettings.getGlideCalibration(context))
    }

    private fun mergeUserWords(context: Context) {
        // Each learned word only joins the languages it was written in.
        LearnedWords.words(context).entries
            .filter { it.value.confirmed }
            .groupBy { Languages.mask(it.value.languages) }
            .forEach { (mask, words) ->
                val learnedTsv = buildString(words.size * 16) {
                    for ((word, learned) in words) {
                        append(word).append('\t').append(learned.freq).append('\n')
                    }
                }
                KrustBridge.safeMergeLearnedWords(learnedTsv, mask)
            }
        for (personal in PersonalWords.list(context)) {
            KrustBridge.safeMergePersonalWord(personal.word, Languages.mask(personal.languages))
        }
        KrustBridge.safeLoadWordHistory(LearnedWords.historyTsv(context))
    }
}