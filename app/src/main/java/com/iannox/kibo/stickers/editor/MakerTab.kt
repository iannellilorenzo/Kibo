package com.iannox.kibo.stickers.editor

import com.iannox.kibo.R

/** A page of what can be changed of a sticker. */
internal enum class MakerTab(private val label: Int) {
    COLLAGE(R.string.sticker_tab_collage),
    SHAPE(R.string.sticker_tab_shape),
    LAYERS(R.string.sticker_tab_layers),
    TONE(R.string.sticker_tab_tone),
    EFFECT(R.string.sticker_tab_effect),
    MOTION(R.string.sticker_tab_motion),
    SOUND(R.string.sticker_tab_sound),
    TEMPLATES(R.string.sticker_tab_templates);

    fun label(draft: StickerDraft) = if (this == COLLAGE && draft.collage?.inTurn == true) R.string.sticker_tab_scenes else label

    companion object {
        /** Those for [draft], which more than one picture may be made as: [isOfMany]. */
        fun of(draft: StickerDraft, isOfMany: Boolean) = entries.filter {
            when (it) {
                COLLAGE -> draft.collage != null
                // Each of many that move is of its own length, and has a part of its own to choose.
                MOTION -> !isOfMany || draft.motion?.isStill != false
                // Each has its own.
                SOUND -> !isOfMany
                else -> true
            }
        }

        /** The one to open on. */
        fun first(draft: StickerDraft, isOfMany: Boolean, hasTemplates: Boolean) = when {
            // One made before is most often opened again for what is written on it.
            draft.design.layers.isNotEmpty() -> LAYERS
            draft.collage != null -> COLLAGE
            isOfMany && hasTemplates -> TEMPLATES
            else -> SHAPE
        }
    }
}
