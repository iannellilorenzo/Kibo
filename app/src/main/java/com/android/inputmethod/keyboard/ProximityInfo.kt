package com.android.inputmethod.keyboard

class ProximityInfo(
    private val mNativeProximityInfo: Long
) {
    constructor(
        localeStr: String,
        maxProximityCharsSize: Int,
        keyWidth: Int,
        keyHeight: Int,
        verticalGap: Int,
        microphoneKeyIndex: Int,
        proximityChars: IntArray,
        keyCount: Int,
        keyXCoordinates: IntArray,
        keyYCoordinates: IntArray,
        keyWidths: IntArray,
        keyHeights: IntArray,
        sweetSpotCenterX: IntArray,
        sweetSpotCenterY: IntArray,
        sweetSpotRadii: IntArray,
        mostProbableString: FloatArray,
        additionalProximity: FloatArray,
        additionalProximity2: FloatArray
    ) : this(
        setProximityInfoNative(
            keyWidth, keyHeight, verticalGap, maxProximityCharsSize,
            keyCount, microphoneKeyIndex, proximityChars, keyXCoordinates,
            keyYCoordinates, keyWidths, keyHeights, sweetSpotCenterX,
            sweetSpotCenterY, sweetSpotRadii, mostProbableString,
            additionalProximity, additionalProximity2
        )
    )

    fun release() {
        if (mNativeProximityInfo != 0L) {
            releaseProximityInfoNative(mNativeProximityInfo)
        }
    }

    companion object {
        @JvmStatic
        private external fun setProximityInfoNative(
            keyWidth: Int, keyHeight: Int, verticalGap: Int, maxProximityCharsSize: Int,
            keyCount: Int, microphoneKeyIndex: Int, proximityChars: IntArray, keyXCoordinates: IntArray,
            keyYCoordinates: IntArray, keyWidths: IntArray, keyHeights: IntArray, sweetSpotCenterX: IntArray,
            sweetSpotCenterY: IntArray, sweetSpotRadii: IntArray, mostProbableString: FloatArray,
            additionalProximity: FloatArray, additionalProximity2: FloatArray
        ): Long

        @JvmStatic
        private external fun releaseProximityInfoNative(nativeProximityInfo: Long)
    }
}