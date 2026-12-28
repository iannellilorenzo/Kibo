package com.iannox.kibo.keyboard

/** What the engine answers a touch with, as its keyboard.rs packs it. */
@JvmInline
internal value class EngineCommand(private val bits: Long) {
    val payload get() = (bits and 0xFFFFFFFFL).toInt()
    val action get() = ((bits ushr 32) and 0xFFL).toInt()
    val rebuildsPage get() = has(40)
    val endsHold get() = has(41)

    /** Whether the payload is a letter another finger left waiting, typed ahead of the action. */
    val flushesChar get() = has(42)
    val changesShift get() = has(43)

    /** The key it found under the finger, by its place on the page. */
    val key get() = ((bits ushr 48) and 0xFFL).toInt()

    private fun has(bit: Int) = (bits ushr bit) and 1L == 1L
}
