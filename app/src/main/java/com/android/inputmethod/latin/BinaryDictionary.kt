package com.android.inputmethod.latin

import com.android.inputmethod.latin.utils.WordInputEventForPersonalization
import java.util.ArrayList

class BinaryDictionary(
    private var mNativeDict: Long
) {
    companion object {
        fun openFile(path: String, startOffset: Long, length: Long, isUpdatable: Boolean): BinaryDictionary? {
            val ptr = openNative(path, startOffset, length, isUpdatable)
            return if (ptr != 0L) BinaryDictionary(ptr) else null
        }

        fun createOnMemory(name: String, weightCodec: Array<String>, dictFlags: Array<String>): BinaryDictionary? {
            val ptr = createOnMemoryNative(0L, name, weightCodec, dictFlags)
            return if (ptr != 0L) BinaryDictionary(ptr) else null
        }

        @JvmStatic
        private external fun openNative(path: String, startOffset: Long, length: Long, isUpdatable: Boolean): Long

        @JvmStatic
        private external fun createOnMemoryNative(
            parentDict: Long, name: String, weightCodec: Array<String>, dictFlags: Array<String>
        ): Long

        @JvmStatic
        private external fun closeNative(nativeDict: Long)

        @JvmStatic
        private external fun getFormatVersionNative(nativeDict: Long): Int

        @JvmStatic
        private external fun getHeaderInfoNative(
            nativeDict: Long, outHeaderFlags: IntArray, outHeaderSize: IntArray,
            outAttributeKeys: ArrayList<String>, outAttributeValues: ArrayList<String>
        )

        @JvmStatic
        private external fun flushNative(nativeDict: Long, path: String): Boolean

        @JvmStatic
        private external fun needsToRunGCNative(nativeDict: Long, isForcingGC: Boolean): Boolean

        @JvmStatic
        private external fun flushWithGCNative(nativeDict: Long): Boolean

        @JvmStatic
        private external fun getSuggestionsNative(
            nativeDict: Long, proximityInfo: Long, traverseSession: Long,
            xCoordinates: IntArray, yCoordinates: IntArray, times: IntArray,
            pointerIds: IntArray, inputType: Int, codes: IntArray,
            suggestOptions: IntArray, prevWords: Array<IntArray>,
            isBeginningOfSentence: BooleanArray, outputWords: Array<IntArray>,
            outputScores: IntArray, outputIndices: IntArray,
            outputTypes: IntArray, outputAttributes: IntArray,
            outputFlags: IntArray, outputShortcutIndices: IntArray,
            outputShortcuts: Array<IntArray>, spaceBarOffsets: FloatArray
        )

        @JvmStatic
        private external fun getProbabilityNative(nativeDict: Long, codePoints: IntArray): Int

        @JvmStatic
        private external fun getMaxProbabilityOfExactMatchesNative(nativeDict: Long, codePoints: IntArray): Int

        @JvmStatic
        private external fun getNgramProbabilityNative(
            nativeDict: Long, prevWords: Array<IntArray>, isBeginningOfSentence: BooleanArray, codePoints: IntArray
        ): Int

        @JvmStatic
        private external fun getWordPropertyNative(
            nativeDict: Long, codePoints: IntArray, isNotAWord: Boolean,
            outUnigramFreq: IntArray, outIsBeginningOfSentence: BooleanArray,
            outNgramContextCount: IntArray, outPrevWordIndices: ArrayList<IntArray>,
            outPrevWordIsBeginningOfSentence: ArrayList<BooleanArray>,
            outNgramFreqs: ArrayList<IntArray>, outShortcutTargets: ArrayList<IntArray>,
            outShortcutFreqs: ArrayList<IntArray>
        )

        @JvmStatic
        private external fun getNextWordNative(
            nativeDict: Long, token: Int, prevWord: IntArray, isBeginningOfSentence: BooleanArray
        ): Int

        @JvmStatic
        private external fun addUnigramEntryNative(
            nativeDict: Long, codePoints: IntArray, probability: Int,
            shortcutTargets: IntArray, shortcutFreqs: IntArray,
            isNotAWord: Boolean, isBeginningOfSentence: Boolean,
            isBlacklisted: Boolean, timestamp: Int
        ): Boolean

        @JvmStatic
        private external fun removeUnigramEntryNative(nativeDict: Long, codePoints: IntArray): Boolean

        @JvmStatic
        private external fun addNgramEntryNative(
            nativeDict: Long, prevWords: Array<IntArray>, isBeginningOfSentence: BooleanArray,
            codePoints: IntArray, probability: Int, timestamp: Int
        ): Boolean

        @JvmStatic
        private external fun removeNgramEntryNative(
            nativeDict: Long, prevWords: Array<IntArray>, isBeginningOfSentence: BooleanArray, codePoints: IntArray
        ): Boolean

        @JvmStatic
        private external fun updateEntriesForWordWithNgramContextNative(
            nativeDict: Long, prevWords: Array<IntArray>, isBeginningOfSentence: BooleanArray,
            codePoints: IntArray, isBeginningOfSentenceWord: Boolean, eventType: Int, timestamp: Int
        ): Boolean

        @JvmStatic
        private external fun updateEntriesForInputEventsNative(
            nativeDict: Long, events: Array<WordInputEventForPersonalization>, maxHistorySize: Int
        ): Int

        @JvmStatic
        private external fun getPropertyNative(nativeDict: Long, key: String): String?

        @JvmStatic
        private external fun isCorruptedNative(nativeDict: Long): Boolean

        @JvmStatic
        private external fun migrateNative(nativeDict: Long, newPath: String, newVersion: Long): Boolean
    }

    fun addUnigram(word: String, probability: Int = 250, shortcut: String? = null, timestamp: Int = (System.currentTimeMillis() / 1000L).toInt()): Boolean {
        if (mNativeDict == 0L || word.isEmpty()) return false
        val cp = word.codePoints().toArray()
        val shortcutCp = shortcut?.takeIf { it.isNotEmpty() }?.codePoints()?.toArray() ?: IntArray(0)
        val shortcutFreqs = if (shortcutCp.isNotEmpty()) intArrayOf(probability) else IntArray(0)
        return addUnigramEntryNative(
            mNativeDict, cp, probability, shortcutCp, shortcutFreqs,
            false, false, false, timestamp
        )
    }

    fun removeUnigram(word: String): Boolean {
        if (mNativeDict == 0L || word.isEmpty()) return false
        return removeUnigramEntryNative(mNativeDict, word.codePoints().toArray())
    }

    fun close() {
        if (mNativeDict != 0L) {
            closeNative(mNativeDict)
            mNativeDict = 0L
        }
    }
}