package com.iannox.kibo.clipboard

import com.iannox.kibo.pictures.JoinActivity

/** The texts to paste together or the pictures to join, in the order they were tapped. */
internal class ClipPicking {
    private val picked = ArrayList<Long>()

    val ids: List<Long> get() = picked
    var isOfPictures = false
        private set

    /** Texts are pasted together and pictures joined, never one with the other. */
    fun takes(clip: ClipboardHistory.Entry) = picked.isEmpty() || clip.isImage == isOfPictures

    /** Puts [clip] after those already picked, or takes it out; false if there is no room for it. */
    fun toggle(clip: ClipboardHistory.Entry): Boolean {
        if (picked.isEmpty()) isOfPictures = clip.isImage
        if (picked.remove(clip.id)) return true
        if (isOfPictures && picked.size == JoinActivity.MOST) return false
        return picked.add(clip.id)
    }
}
