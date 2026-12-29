package com.iannox.kibo.clipboard

import com.iannox.kibo.clipboard.ClipboardHistory.Entry
import com.iannox.kibo.pictures.JoinActivity

/** The clips to do something with together, in the order they were tapped. */
internal class ClipPicking {
    private val picked = LinkedHashMap<Long, Entry>()

    val ids: List<Long> get() = picked.keys.toList()
    val clips: Collection<Entry> get() = picked.values

    /** Texts are pasted one after the other. */
    val canPaste get() = picked.isNotEmpty() && clips.none { it.isImage }
    val canJoin get() = picked.size in 2..JoinActivity.MOST && clips.all { it.isImage }

    /** Puts [clip] after those already picked, or takes it out. */
    fun toggle(clip: Entry) {
        if (picked.remove(clip.id) == null) picked[clip.id] = clip
    }

    fun hasAll(clips: List<Entry>) = clips.all { it.id in picked }

    /** Picks all of [clips], or none of them if they all were. */
    fun toggleAll(clips: List<Entry>) {
        if (hasAll(clips)) clips.forEach { picked.remove(it.id) } else clips.forEach { picked.putIfAbsent(it.id, it) }
    }

    /** Of those picked, some may have expired: only the ones in [clips] are left. */
    fun keepOnly(clips: List<Entry>) {
        picked.keys.retainAll(clips.mapTo(HashSet()) { it.id })
    }
}
