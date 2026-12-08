package com.iannox.kibo

object KrustBridge {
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

    const val LANG_MASK_IT = 1
    const val LANG_MASK_EN = 2
    const val LANG_MASK_ES = 4
    const val LANG_MASK_DE = 8
    const val LANG_MASK_FR = 16
    const val LANG_MASK_ALL = LANG_MASK_IT or LANG_MASK_EN or LANG_MASK_ES or LANG_MASK_DE or LANG_MASK_FR

    init {
        System.loadLibrary("krust")
    }

    external fun updateConfig(autoCaps: Boolean, backspaceByWord: Boolean, density: Float)
    external fun syncEditorInfo(packageName: String, inputType: Int, imeOptions: Int)
    external fun updateKeyMap(ids: IntArray, codes: IntArray, bounds: FloatArray)
    external fun onPointerDown(pointerId: Int, x: Float, y: Float, eventTimeMs: Long): Long
    external fun onPointerMove(pointerId: Int, x: Float, y: Float): Long
    external fun onLongPressActivated(pointerId: Int)
    external fun onPointerUp(pointerId: Int): Long
    external fun onPointerCancel()
    external fun onDirectChar(codepoint: Int): Long
    external fun getAlternates(code: Int): String
    external fun getLayoutMode(): Int
    external fun getShiftState(): Int
    external fun setAutoShift(capitalize: Boolean): Boolean
    external fun getImeAction(): Int
    external fun nativeLoadDictionary(dictTsv: String)
    external fun nativeUpdateKeyGeometry(chars: String, xs: FloatArray, ys: FloatArray)
    external fun nativePredictWord(
        typedWord: String,
        tapXs: FloatArray,
        tapYs: FloatArray,
        prevWord: String,
        maxResults: Int = 3
    ): Array<String>
    external fun nativePredictNextWords(prevWord: String, maxResults: Int): Array<String>
    external fun nativeLearnWord(word: String, boost: Int = 250)
    external fun nativeClearDictionary()
    external fun nativeMergeDictionary(dictText: String, langMask: Int)
    external fun nativeMergeLearnedWords(wordsText: String, langMask: Int)
    external fun nativeLearnableWord(word: String): String?
    external fun nativeExplainPrediction(typedWord: String, prevWord: String): String?
    external fun nativeLikelyTypos(words: String): Array<String>
    external fun nativeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int): Int
    external fun nativeCountBinaryDictionary(dictBytes: ByteArray): Int
    external fun nativeBinaryDictionaryLocale(dictBytes: ByteArray): String?
    external fun nativeSetActiveLanguageMask(langMask: Int)
    external fun nativeGetIndexedWordCount(): Int
    external fun nativeClearPersonalWords()
    external fun nativeSetBlockedWords(words: String)
    external fun nativeSetSplitWords(enabled: Boolean)
    external fun nativeCalibrateGlide(samples: String): String?
    external fun nativeSetGlideCalibration(spec: String)
    external fun nativeAddPersonalWord(word: String, langMask: Int)

    fun safeClearDictionary() {
        try { nativeClearDictionary() } catch (_: Throwable) {}
    }

    fun safeMergeDictionary(dictText: String, langMask: Int = LANG_MASK_ALL) {
        try { nativeMergeDictionary(dictText, langMask) } catch (_: Throwable) {}
    }

    /** Words the user wrote, as `word\tfreq` lines: their spellings outrank word-list debris. */
    fun safeMergeLearnedWords(wordsText: String, langMask: Int) {
        try { nativeMergeLearnedWords(wordsText, langMask) } catch (_: Throwable) {}
    }

    /** Merges an AOSP `.dict` file; returns the words read, or -1 if it cannot be decoded. */
    fun safeMergeBinaryDictionary(dictBytes: ByteArray, langMask: Int): Int =
        try { nativeMergeBinaryDictionary(dictBytes, langMask) } catch (_: Throwable) { -1 }

    /** Words in an AOSP `.dict` file without loading it, or -1 if the engine cannot read it. */
    fun safeCountBinaryDictionary(dictBytes: ByteArray): Int =
        try { nativeCountBinaryDictionary(dictBytes) } catch (_: Throwable) { -1 }

    /** The locale an AOSP dictionary declares ("it", "en_US"); null for word lists. */
    fun safeBinaryDictionaryLocale(dictBytes: ByteArray): String? =
        try { nativeBinaryDictionaryLocale(dictBytes) } catch (_: Throwable) { null }

    fun safeSetActiveLanguageMask(langMask: Int) {
        try { nativeSetActiveLanguageMask(langMask) } catch (_: Throwable) {}
    }

    fun safeGetIndexedWordCount(): Int = try {
        nativeGetIndexedWordCount()
    } catch (_: Throwable) {
        0
    }

    fun safeClearPersonalWords() {
        try { nativeClearPersonalWords() } catch (_: Throwable) {}
    }

    fun safeSetBlockedWords(words: Collection<String>) {
        try { nativeSetBlockedWords(words.joinToString("\n")) } catch (_: Throwable) {}
    }

    fun safeSetSplitWords(enabled: Boolean) {
        try { nativeSetSplitWords(enabled) } catch (_: Throwable) {}
    }

    /** Glide decoding fitted to recorded swipes: first-guess accuracy on held-out ones, before and after. */
    class GlideFit(val before: Float, val after: Float, val swipes: Int, val spec: String, val raw: String) {
        companion object {
            fun parse(raw: String): GlideFit? {
                val cols = raw.split('\t')
                if (cols.size != 4) return null
                return GlideFit(
                    cols[0].toFloatOrNull() ?: return null,
                    cols[1].toFloatOrNull() ?: return null,
                    cols[2].toIntOrNull() ?: return null,
                    cols[3],
                    raw
                )
            }
        }
    }

    /** Blocks for up to a minute or two: call it off the main thread. Null with too few swipes. */
    fun safeCalibrateGlide(samples: String): GlideFit? =
        try { nativeCalibrateGlide(samples)?.let(GlideFit::parse) } catch (_: Throwable) { null }

    fun safeSetGlideCalibration(spec: String) {
        try { nativeSetGlideCalibration(spec) } catch (_: Throwable) {}
    }

    fun safeAddPersonalWord(word: String, langMask: Int = LANG_MASK_ALL) {
        try { nativeAddPersonalWord(word, langMask) } catch (_: Throwable) {}
    }

    fun safeUpdateKeyGeometry(chars: String, xs: FloatArray, ys: FloatArray) {
        try { nativeUpdateKeyGeometry(chars, xs, ys) } catch (_: Throwable) {}
    }

    fun safePredictWord(
        typedWord: String,
        tapXs: FloatArray,
        tapYs: FloatArray,
        prevWord: String,
        maxResults: Int = 3
    ): Array<String> = try {
        nativePredictWord(typedWord, tapXs, tapYs, prevWord, maxResults)
    } catch (_: Throwable) {
        emptyArray()
    }

    /** Words likely to follow [prevWord] (lowercase; "" at a sentence start). */
    fun safePredictNextWords(prevWord: String, maxResults: Int = 3): Array<String> = try {
        nativePredictNextWords(prevWord, maxResults)
    } catch (_: Throwable) {
        emptyArray()
    }

    /** The engine's reading of [typedWord] after [prevWord], for the diagnostics in Settings. */
    fun safeExplainPrediction(typedWord: String, prevWord: String): String =
        try { nativeExplainPrediction(typedWord, prevWord).orEmpty() } catch (_: Throwable) { "" }

    /** Each of [words] that looks like a slip of a dictionary word, mapped to that word. */
    fun safeLikelyTypos(words: Collection<String>): Map<String, String> = try {
        nativeLikelyTypos(words.joinToString("\n")).mapNotNull { line ->
            line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }.toMap()
    } catch (_: Throwable) {
        emptyMap()
    }

    /** What learning [word] records: "acqua" for "dell'acqua", "l'ho" as it is. */
    fun safeLearnableWord(word: String): String =
        try { nativeLearnableWord(word) ?: word } catch (_: Throwable) { word }

    fun safeLearnWord(word: String, boost: Int = 250) {
        try { nativeLearnWord(word, boost) } catch (_: Throwable) {}
    }

    external fun nativeDecodeGlide(
        xs: FloatArray,
        ys: FloatArray,
        prevWord: String,
        maxResults: Int = 3
    ): Array<String>
    external fun nativeRecordWordHistory(prevWord: String, word: String, delta: Int)
    external fun nativeLoadWordHistory(historyTsv: String)

    fun safeDecodeGlide(
        xs: FloatArray,
        ys: FloatArray,
        prevWord: String = "",
        maxResults: Int = 3
    ): Array<String> = try {
        nativeDecodeGlide(xs, ys, prevWord, maxResults)
    } catch (_: Throwable) {
        emptyArray()
    }

    fun safeRecordWordHistory(prevWord: String, word: String, delta: Int) {
        try { nativeRecordWordHistory(prevWord, word, delta) } catch (_: Throwable) {}
    }

    fun safeLoadWordHistory(historyTsv: String) {
        try { nativeLoadWordHistory(historyTsv) } catch (_: Throwable) {}
    }
}