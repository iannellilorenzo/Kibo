package com.android.inputmethod.latin

class DicTraverseSession(
    locale: String,
    dictId: Long
) {
    private var mNativeDicTraverseSession: Long = setDicTraverseSessionNative(locale, dictId)

    fun init(dictId: Long, prevWords: IntArray, isBeginningOfSentence: Int) {
        if (mNativeDicTraverseSession != 0L) {
            initDicTraverseSessionNative(mNativeDicTraverseSession, dictId, prevWords, isBeginningOfSentence)
        }
    }

    fun release() {
        if (mNativeDicTraverseSession != 0L) {
            releaseDicTraverseSessionNative(mNativeDicTraverseSession)
            mNativeDicTraverseSession = 0L
        }
    }

    companion object {
        @JvmStatic
        private external fun setDicTraverseSessionNative(locale: String, dictId: Long): Long

        @JvmStatic
        private external fun initDicTraverseSessionNative(
            session: Long, dictId: Long, prevWords: IntArray, isBeginningOfSentence: Int
        )

        @JvmStatic
        private external fun releaseDicTraverseSessionNative(session: Long)
    }
}