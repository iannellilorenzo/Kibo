package com.iannox.kibo.keyboard

/** The key under each finger, by its place on the page, -1 for none. */
internal class HeldKeys {
    // By pointer id: Android's go up to 31.
    private val keys = IntArray(32) { -1 }

    var fingers = 0
        private set

    /** The fingers, a bit each, that were on the keys when one landed on the bar. */
    private var beforeBar = 0
    val anyBeforeBar get() = beforeBar != 0

    operator fun get(pointerId: Int) = keys[pointerId]

    fun hold(pointerId: Int, key: Int) {
        if (keys[pointerId] == -1) fingers++
        keys[pointerId] = key
    }

    /** The key the finger was on. */
    fun release(pointerId: Int): Int {
        val key = keys[pointerId]
        if (key != -1) {
            keys[pointerId] = -1
            beforeBar = beforeBar and (1 shl pointerId).inv()
            fingers--
        }
        return key
    }

    fun clear() {
        keys.fill(-1)
        fingers = 0
        beforeBar = 0
    }

    fun firstFinger() = keys.indexOfFirst { it != -1 }

    /** Goes on well with [action] letting go of keys. */
    inline fun forEach(action: (pointerId: Int, key: Int) -> Unit) {
        for (pointerId in keys.indices) if (keys[pointerId] != -1) action(pointerId, keys[pointerId])
    }

    fun barTouched() {
        beforeBar = 0
        forEach { pointerId, _ -> beforeBar = beforeBar or (1 shl pointerId) }
    }

    fun barReleased() {
        beforeBar = 0
    }

    fun wasBeforeBar(pointerId: Int) = (beforeBar ushr pointerId) and 1 == 1
}
