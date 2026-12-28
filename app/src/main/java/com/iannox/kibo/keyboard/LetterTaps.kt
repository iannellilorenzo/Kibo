package com.iannox.kibo.keyboard

/**
 * Where each letter of the word being typed was tapped, in fractions of the keyboard's size: how
 * autocorrect tells a slip onto a neighbouring key from a wrong letter.
 */
internal class LetterTaps {
    private val xs = ArrayList<Float>(32)
    private val ys = ArrayList<Float>(32)

    fun add(x: Float, y: Float) {
        xs.add(x.coerceIn(0f, 1f))
        ys.add(y.coerceIn(0f, 1f))
    }

    fun removeLast() {
        if (xs.isEmpty()) return
        xs.removeAt(xs.size - 1)
        ys.removeAt(ys.size - 1)
    }

    fun clear() {
        xs.clear()
        ys.clear()
    }

    /** The taps of a word of [length] letters; all -1, unknown to the engine, when they do not match it. */
    fun ofWord(length: Int): Pair<FloatArray, FloatArray> {
        if (xs.size != length) return FloatArray(length) { -1f } to FloatArray(length) { -1f }
        return xs.toFloatArray() to ys.toFloatArray()
    }
}
