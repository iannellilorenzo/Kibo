package com.android.inputmethod.latin.utils

class WordInputEventForPersonalization(
    val mTargetWord: IntArray,
    val mPrevWordsCount: Int,
    val mPrevWordArray: Array<IntArray>,
    val mIsPrevWordBeginningOfSentenceArray: BooleanArray,
    val mIsValid: Boolean,
    val mTimestamp: Long
)