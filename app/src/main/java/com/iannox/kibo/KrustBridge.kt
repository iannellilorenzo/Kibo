package com.iannox.kibo

import android.util.Log

/** What the dictionaries ask of the engine: host tests, where krust cannot run, replace it. */
interface DictionaryEngine {
    fun safeBeginLoad()
    fun safeMergeDictionary(dictText: String, langMask: Int): Int
    fun safeMergeVocabulary(words: ByteArray, langMask: Int): Int
    fun safeMergePairs(pairs: ByteArray, langMask: Int): Int
    fun safeMergeNextWords(nextWords: ByteArray, langMask: Int): Int
    fun safeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int): Int
    fun safeCountBinaryDictionary(dictBytes: ByteArray): Int
}

/** What learning the user's words asks of the engine, which host tests replace too. */
interface LearningEngine {
    fun safeLearnableWord(word: String): String
    fun safeLearnWord(word: String, boost: Int)
    fun safeUnlearnWord(word: String, boost: Int)
    fun safeRecordWordHistory(prevWord: String, word: String, delta: Int)
    fun safeSetBlockedWords(words: Collection<String>)
    fun safeAddPersonalWord(word: String, langMask: Int)
    fun safeIsInDictionary(word: String): Boolean
}

/** Where the user taps each key, which host tests replace too. */
interface TapEngine {
    /** What [WritingEngine.safeLearnTaps] learned so far, "" for nothing. */
    fun safeTapHabits(): String
    fun safeSetTapHabits(habits: String)
}

/** What a touch asks of the engine, which host tests replace too. Most calls answer with a packed command. */
interface TouchEngine {
    fun onPointerDown(pointerId: Int, x: Float, y: Float, eventTimeMs: Long): Long
    fun onPointerMove(pointerId: Int, x: Float, y: Float): Long
    fun onLongPressActivated(pointerId: Int)
    fun onPointerUp(pointerId: Int): Long
    fun onPointerCancel()
    fun onDirectChar(codepoint: Int): Long
    fun onSlidChar(codepoint: Int): Long
    fun getLayoutMode(): Int
    fun getShiftState(): Int
}

/** What writing words asks of the engine, which host tests replace too. */
interface WritingEngine : LearningEngine {
    fun safePredictWord(
        typedWord: String,
        tapXs: FloatArray,
        tapYs: FloatArray,
        prevWord: String,
        maxResults: Int = 3
    ): Array<String>

    /** The words the user writes after [prevWord] and, with [everyones], those that usually come after it. */
    fun safePredictNextWords(prevWord: String, maxResults: Int = 3, everyones: Boolean = true): Array<String>
    fun safeFollowSentence(recent: String)

    /** Learns from the taps that wrote [typed] where the keys of [meant] are aimed at, both of as many letters. */
    fun safeLearnTaps(typed: String, meant: String, tapXs: FloatArray, tapYs: FloatArray)

    /**
     * What a swipe read as [written] should have been now that [next] follows it: one of the [others] it fitted,
     * or null to leave it.
     */
    fun safeReviseGlide(xs: FloatArray, ys: FloatArray, prevWord: String, written: String, others: List<String>, next: String): String?
    fun getShiftState(): Int
    fun setAutoShift(capitalize: Boolean): Boolean
    fun getImeAction(): Int
}

/** What the keys of a page depend on in the engine, which host tests replace too. */
interface PageEngine {
    fun getLayoutMode(): Int
    fun getShiftState(): Int
    fun getImeAction(): Int
    fun getAlternates(code: Int): String
}

object KrustBridge : DictionaryEngine, WritingEngine, TapEngine, TouchEngine, PageEngine {
    const val LAYOUT_LETTERS = 0
    const val LAYOUT_SYMBOLS = 1
    const val LAYOUT_SYMBOLS_ALT = 2
    const val LAYOUT_NUMPAD = 3

    const val SHIFT_OFF = 0
    const val SHIFT_ONCE = 1
    const val SHIFT_CAPS = 2

    const val KEY_SHIFT = -1
    const val KEY_BACKSPACE = -2
    const val KEY_TO_SYMBOLS = -3
    const val KEY_TO_LETTERS = -4
    const val KEY_TO_SYMBOLS_ALT = -5
    const val KEY_ENTER = -6

    const val ACTION_NONE = 0
    const val ACTION_COMMIT_CHAR = 1
    const val ACTION_BACKSPACE = 2
    const val ACTION_ENTER = 3
    const val ACTION_MOVE_CURSOR = 4
    const val ACTION_DELETE_WORD = 5

    /** As many more words before the cursor as the payload, or as many less, are to be deleted. */
    const val ACTION_MARK_WORDS = 6

    /** Not the engine's: the finger that marked them lifted, and they go unless the payload is 0. */
    const val ACTION_END_MARK = 7

    const val LANG_MASK_IT = 1
    const val LANG_MASK_EN = 2
    const val LANG_MASK_ES = 4
    const val LANG_MASK_DE = 8
    const val LANG_MASK_FR = 16
    const val LANG_MASK_ALL = LANG_MASK_IT or LANG_MASK_EN or LANG_MASK_ES or LANG_MASK_DE or LANG_MASK_FR

    /** A merge's answer when the dictionary made the engine fail: the load has to begin again without it. */
    const val LOAD_LOST = -2

    init {
        System.loadLibrary("krust")
    }

    external fun updateConfig(autoCaps: Boolean, backspaceSwipe: Int, density: Float)
    external fun syncEditorInfo(packageName: String, inputType: Int, imeOptions: Int)
    external fun updateKeyMap(ids: IntArray, codes: IntArray, bounds: FloatArray)
    external override fun onPointerDown(pointerId: Int, x: Float, y: Float, eventTimeMs: Long): Long
    external override fun onPointerMove(pointerId: Int, x: Float, y: Float): Long
    external override fun onLongPressActivated(pointerId: Int)
    external override fun onPointerUp(pointerId: Int): Long
    external override fun onPointerCancel()
    external override fun onDirectChar(codepoint: Int): Long
    external override fun onSlidChar(codepoint: Int): Long
    external override fun getAlternates(code: Int): String
    external override fun getLayoutMode(): Int
    external override fun getShiftState(): Int
    external override fun setAutoShift(capitalize: Boolean): Boolean
    external override fun getImeAction(): Int

    /** Leaves the symbols for the letters; false on any other page. */
    external fun leaveSymbols(): Boolean
    external fun nativeUpdateKeyGeometry(chars: String, xs: FloatArray, ys: FloatArray)
    external fun nativePredictWord(
        typedWord: String,
        tapXs: FloatArray,
        tapYs: FloatArray,
        prevWord: String,
        maxResults: Int = 3
    ): Array<String>?
    external fun nativeMisspelled(word: String, prevWord: String, maxResults: Int): Array<String>?
    external fun nativeFollowSentence(recent: String)
    external fun nativeLearnTaps(typed: String, meant: String, tapXs: FloatArray, tapYs: FloatArray)
    external fun nativeTapHabits(): String?
    external fun nativeSetTapHabits(habits: String)
    external fun nativePredictNextWords(prevWord: String, maxResults: Int, everyones: Boolean): Array<String>?
    external fun nativeLearnWord(word: String, boost: Int = 250)
    external fun nativeUnlearnWord(word: String, boost: Int)
    external fun nativeLoadKeySounds(samples: ShortArray, lengths: IntArray)
    external fun nativeWakeKeySounds(): Boolean
    external fun nativeRestKeySounds()
    external fun nativePlayKeySound(sound: Int, volume: Float): Boolean
    external fun nativeBeginLoad()
    external fun nativeCommitLoad()
    external fun nativeEndLoad()
    external fun nativeMergeDictionary(dictText: String, langMask: Int): Int
    external fun nativeMergeVocabulary(words: ByteArray, langMask: Int): Int
    external fun nativeMergePairs(pairs: ByteArray, langMask: Int): Int
    external fun nativeMergeNextWords(nextWords: ByteArray, langMask: Int): Int
    external fun nativeMergeLearnedWords(wordsText: String, langMask: Int)
    external fun nativeMergeContactNames(names: String)
    external fun nativeLearnableWord(word: String): String?
    external fun nativeIsInDictionary(word: String): Boolean
    external fun nativeExplainPrediction(typedWord: String, prevWord: String): String?
    external fun nativeLikelyTypos(words: String): Array<String>?
    external fun nativeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int): Int
    external fun nativeCountBinaryDictionary(dictBytes: ByteArray): Int
    external fun nativeBinaryDictionaryLocale(dictBytes: ByteArray): String?
    external fun nativeSetActiveLanguageMask(langMask: Int)
    external fun nativeSetBlockedWords(words: String)
    external fun nativeSetSplitWords(enabled: Boolean)
    external fun nativeCalibrateGlide(samples: String): String?
    external fun nativeSetGlideCalibration(spec: String)
    external fun nativeReadRecordedSwipes(lines: String): String?
    external fun nativeMergePersonalWord(word: String, langMask: Int)
    external fun nativeAddPersonalWord(word: String, langMask: Int)
    external fun nativeDecodeGlide(
        xs: FloatArray,
        ys: FloatArray,
        prevWord: String,
        maxResults: Int = 3
    ): Array<String>?
    external fun nativeReviseGlide(
        xs: FloatArray,
        ys: FloatArray,
        prevWord: String,
        written: String,
        others: String,
        next: String
    ): String?
    external fun nativeRecordWordHistory(prevWord: String, word: String, delta: Int)
    external fun nativeLoadWordHistory(historyTsv: String)

    // A mismatched native library throws UnsatisfiedLinkError: the feature behind the call falls back to
    // [fallback] instead of crashing the keyboard, and logcat still shows why. Where the engine itself
    // fails, the arrays and strings it returns are null.
    private inline fun <T> guarded(fallback: T, call: () -> T): T = try {
        call()
    } catch (e: Throwable) {
        Log.w("KrustBridge", "native call failed", e)
        fallback
    }

    /**
     * Starts a load: the dictionaries, learned and personal words and history merged from here on
     * replace those in use all at once, with [safeCommitLoad]. Until then nothing changes for who types.
     */
    override fun safeBeginLoad() = guarded(Unit) { nativeBeginLoad() }

    fun safeCommitLoad() = guarded(Unit) { nativeCommitLoad() }

    /** Frees the words a load replaced, or those of one that failed: always the last step. */
    fun safeEndLoad() = guarded(Unit) { nativeEndLoad() }

    /** Merges a word list; negative if it failed, as for [safeMergeBinaryDictionary]. */
    override fun safeMergeDictionary(dictText: String, langMask: Int): Int =
        guarded(-1) { nativeMergeDictionary(dictText, langMask) }

    /** The words that come with Kibo, trusted like those of an AOSP dictionary. In UTF-8: as a String they would be copied three times. */
    override fun safeMergeVocabulary(words: ByteArray, langMask: Int): Int =
        guarded(-1) { nativeMergeVocabulary(words, langMask) }

    /** The words that often follow another, to tell apart those written alike. */
    override fun safeMergePairs(pairs: ByteArray, langMask: Int): Int =
        guarded(-1) { nativeMergePairs(pairs, langMask) }

    /** The words that follow another most, to suggest before anything is typed. */
    override fun safeMergeNextWords(nextWords: ByteArray, langMask: Int): Int =
        guarded(-1) { nativeMergeNextWords(nextWords, langMask) }

    /** The [sounds] of the keys, in 16 bits and 48000 samples a second. This, waking and resting take a moment: not for the main thread. */
    fun safeLoadKeySounds(sounds: List<ShortArray>) = guarded(Unit) {
        val lengths = IntArray(sounds.size) { sounds[it].size }
        val all = ShortArray(lengths.sum())
        var at = 0
        for (sound in sounds) {
            sound.copyInto(all, at)
            at += sound.size
        }
        nativeLoadKeySounds(all, lengths)
    }

    /** Has the phone ready to play them at once. False if it can not. */
    fun safeWakeKeySounds(): Boolean = guarded(false) { nativeWakeKeySounds() }
    fun safeRestKeySounds() = guarded(Unit) { nativeRestKeySounds() }

    /** False when they have to be woken for it to be heard. */
    fun safePlayKeySound(sound: Int, volume: Float): Boolean = guarded(false) { nativePlayKeySound(sound, volume) }

    /** Words the user wrote, as `word\tfreq` lines: their spellings outrank word-list debris. */
    fun safeMergeLearnedWords(wordsText: String, langMask: Int) =
        guarded(Unit) { nativeMergeLearnedWords(wordsText, langMask) }

    /** The names of people the user knows, one a line. */
    fun safeMergeContactNames(names: String) = guarded(Unit) { nativeMergeContactNames(names) }

    /** Merges an AOSP `.dict` file; returns the words read, -1 if it cannot be decoded, or [LOAD_LOST]. */
    override fun safeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int): Int =
        guarded(-1) { nativeMergeBinaryDictionary(dictBytes, langMask) }

    /** Words in an AOSP `.dict` file without loading it, or -1 if the engine cannot read it. */
    override fun safeCountBinaryDictionary(dictBytes: ByteArray): Int =
        guarded(-1) { nativeCountBinaryDictionary(dictBytes) }

    /** The locale an AOSP dictionary declares ("it", "en_US"); null for word lists. */
    fun safeBinaryDictionaryLocale(dictBytes: ByteArray): String? =
        guarded(null) { nativeBinaryDictionaryLocale(dictBytes) }

    fun safeSetActiveLanguageMask(langMask: Int) = guarded(Unit) { nativeSetActiveLanguageMask(langMask) }

    override fun safeSetBlockedWords(words: Collection<String>) =
        guarded(Unit) { nativeSetBlockedWords(words.joinToString("\n")) }

    fun safeSetSplitWords(enabled: Boolean) = guarded(Unit) { nativeSetSplitWords(enabled) }

    /**
     * A glide tuning run. Accuracies are first-guess shares on swipes held out of the fit: with the
     * default weights, with the tuning that was in use, and with [spec], the best of all three
     * ("" when it is the defaults). [changed] tells whether [spec] replaced the tuning in use.
     */
    class GlideFit(
        val changed: Boolean,
        val before: Float,
        val current: Float,
        val after: Float,
        val swipes: Int,
        val spec: String,
        val raw: String
    ) {
        companion object {
            fun parse(raw: String): GlideFit? {
                val c = raw.split('\t')
                return when (c.size) {
                    6 -> GlideFit(
                        c[0] == "1",
                        c[1].toFloatOrNull() ?: return null,
                        c[2].toFloatOrNull() ?: return null,
                        c[3].toFloatOrNull() ?: return null,
                        c[4].toIntOrNull() ?: return null,
                        c[5],
                        raw
                    )
                    // Saved by 0.28.0, which applied every fit it reported.
                    4 -> {
                        val before = c[0].toFloatOrNull() ?: return null
                        GlideFit(
                            true,
                            before,
                            before,
                            c[1].toFloatOrNull() ?: return null,
                            c[2].toIntOrNull() ?: return null,
                            c[3],
                            raw
                        )
                    }
                    else -> null
                }
            }
        }
    }

    /** Blocks for up to a minute or two: call it off the main thread. Null with too few swipes. */
    fun safeCalibrateGlide(samples: String): GlideFit? =
        guarded(null) { nativeCalibrateGlide(samples)?.let(GlideFit::parse) }

    /**
     * Replays recorded lines with the current tuning: per line, whether the first guess was the
     * recorded word and what it was, or null for a swipe drawn on other keys. Off the main thread.
     */
    fun safeReadRecordedSwipes(lines: List<String>): List<Pair<Boolean, String>?> {
        val out = guarded(null) { nativeReadRecordedSwipes(lines.joinToString("\n")) }
            ?: return List(lines.size) { null }
        val results = out.split('\n')
        return List(lines.size) { i ->
            results.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { it.startsWith("1") to it.substringAfter('\t') }
        }
    }

    fun safeSetGlideCalibration(spec: String) = guarded(Unit) { nativeSetGlideCalibration(spec) }

    /** A word of the user's dictionary, for the load under way. */
    fun safeMergePersonalWord(word: String, langMask: Int) = guarded(Unit) { nativeMergePersonalWord(word, langMask) }

    /** The same, for the engine in use: suggested from now on. */
    override fun safeAddPersonalWord(word: String, langMask: Int) =
        guarded(Unit) { nativeAddPersonalWord(word, langMask) }

    fun safeUpdateKeyGeometry(chars: String, xs: FloatArray, ys: FloatArray) =
        guarded(Unit) { nativeUpdateKeyGeometry(chars, xs, ys) }

    override fun safePredictWord(
        typedWord: String,
        tapXs: FloatArray,
        tapYs: FloatArray,
        prevWord: String,
        maxResults: Int
    ): Array<String> = guarded(null) { nativePredictWord(typedWord, tapXs, tapYs, prevWord, maxResults) } ?: emptyArray()

    /** Tells the languages written together apart by [recent], the text before the word at the cursor. */
    override fun safeFollowSentence(recent: String) = guarded(Unit) { nativeFollowSentence(recent) }

    override fun safeLearnTaps(typed: String, meant: String, tapXs: FloatArray, tapYs: FloatArray) =
        guarded(Unit) { nativeLearnTaps(typed, meant, tapXs, tapYs) }

    override fun safeTapHabits(): String = guarded("") { nativeTapHabits().orEmpty() }

    override fun safeSetTapHabits(habits: String) = guarded(Unit) { nativeSetTapHabits(habits) }

    /** Words likely to follow [prevWord] (lowercase; "" at a sentence start). */
    override fun safePredictNextWords(prevWord: String, maxResults: Int, everyones: Boolean): Array<String> =
        guarded(null) { nativePredictNextWords(prevWord, maxResults, everyones) } ?: emptyArray()

    /** Better spellings of a word already written, best first; none when it may well be right. */
    fun safeMisspelled(word: String, prevWord: String, maxResults: Int): Array<String> =
        guarded(null) { nativeMisspelled(word, prevWord, maxResults) } ?: emptyArray()

    /** The engine's reading of [typedWord] after [prevWord], for the diagnostics in Settings. */
    fun safeExplainPrediction(typedWord: String, prevWord: String): String =
        guarded("") { nativeExplainPrediction(typedWord, prevWord).orEmpty() }

    /** Each of [words] that looks like a slip of a dictionary word, mapped to that word. */
    fun safeLikelyTypos(words: Collection<String>): Map<String, String> = guarded(emptyMap()) {
        nativeLikelyTypos(words.joinToString("\n")).orEmpty().mapNotNull { line ->
            line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }.toMap()
    }

    /** What learning [word] records: "acqua" for "dell'acqua", "l'ho" as it is. */
    override fun safeLearnableWord(word: String): String =
        guarded(word) { nativeLearnableWord(word) ?: word }

    /** Whether a dictionary, the user's own included, holds [word]. */
    override fun safeIsInDictionary(word: String): Boolean = guarded(false) { nativeIsInDictionary(word) }

    override fun safeLearnWord(word: String, boost: Int) = guarded(Unit) { nativeLearnWord(word, boost) }
    override fun safeUnlearnWord(word: String, boost: Int) = guarded(Unit) { nativeUnlearnWord(word, boost) }

    fun safeDecodeGlide(
        xs: FloatArray,
        ys: FloatArray,
        prevWord: String = "",
        maxResults: Int = 3
    ): Array<String> = guarded(null) { nativeDecodeGlide(xs, ys, prevWord, maxResults) } ?: emptyArray()

    override fun safeReviseGlide(
        xs: FloatArray, ys: FloatArray, prevWord: String, written: String, others: List<String>, next: String
    ): String? = guarded(null) { nativeReviseGlide(xs, ys, prevWord, written, others.joinToString("\n"), next) }

    override fun safeRecordWordHistory(prevWord: String, word: String, delta: Int) =
        guarded(Unit) { nativeRecordWordHistory(prevWord, word, delta) }

    fun safeLoadWordHistory(historyTsv: String) = guarded(Unit) { nativeLoadWordHistory(historyTsv) }
}