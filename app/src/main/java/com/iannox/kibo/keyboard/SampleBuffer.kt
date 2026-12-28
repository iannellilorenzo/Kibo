package com.iannox.kibo.keyboard

/** A growable FloatArray, so touch samples are stored without boxing each one into a Float. */
internal class SampleBuffer(initialCapacity: Int) {
    private var data = FloatArray(initialCapacity.coerceAtLeast(1))

    var size = 0
        private set

    operator fun get(index: Int): Float {
        if (index !in 0 until size) throw IndexOutOfBoundsException("$index of $size")
        return data[index]
    }

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    fun clear() {
        size = 0
    }

    fun toFloatArray(): FloatArray = data.copyOf(size)
}
