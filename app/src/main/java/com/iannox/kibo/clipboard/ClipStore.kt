package com.iannox.kibo.clipboard

/** The clips, as the panels see them. */
internal interface ClipStore {
    fun entries(): List<ClipboardHistory.Entry>
    fun togglePin(id: Long)
    fun delete(id: Long)
    /** All but the pinned ones. */
    fun clearUnpinned()
    /** How many of those deleted last can still come back. */
    val restorable: Int
    fun restoreDeleted()
    fun forgetDeleted()
}
