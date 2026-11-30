package com.android.inputmethod.latin.utils

object BinaryDictionaryUtils {
    @JvmStatic
    external fun createEmptyDictFileNative(
        path: String, version: Long, locale: String,
        attributeKeys: Array<String>, attributeValues: Array<String>
    ): Boolean

    @JvmStatic
    external fun calcNormalizedScoreNative(before: IntArray, after: IntArray, length: Int): Float

    @JvmStatic
    external fun setCurrentTimeForTestNative(time: Int): Int
}