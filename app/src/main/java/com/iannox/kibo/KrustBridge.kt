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

    init {
        System.loadLibrary("krust")
    }

    external fun updateConfig(autoCaps: Boolean)
    external fun syncEditorInfo(inputType: Int, imeOptions: Int)
    external fun updateKeyMap(ids: IntArray, codes: IntArray, bounds: FloatArray)
    external fun hitTest(x: Float, y: Float): Int
    external fun onKeyTrigger(code: Int): Long
    external fun getLayoutMode(): Int
    external fun getShiftState(): Int
}