package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.graphics.Bitmap
import com.iannox.kibo.stickers.SoundPicker
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.TextFill
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows

/** All that can be changed of [draft], a [MakerTab] at a time. */
internal class MakerTabs(
    private val activity: Activity,
    private val draft: StickerDraft,
    private val isOfMany: Boolean,
    private val collages: CollageMaker,
    private val layers: LayerPicker,
    private val sounds: SoundPicker,
    private val shown: () -> Bitmap?
) {
    /** Empty until what the sticker is made of is read. */
    val view = activity.column()
    private var section: StickerSection? = null
    /** Picked before then, as after Android closed Kibo behind the picker. */
    private var waiting: StickerLayer? = null

    fun open(first: MakerTab) {
        show(first)
        waiting?.let(::add)
        waiting = null
    }

    /** Something else changed what is on show. */
    fun refresh() {
        section?.refresh()
    }

    private fun show(tab: MakerTab) {
        draft.turnTo(tab)
        val section = sectionOf(tab).also { section = it }
        val names = MakerTab.of(draft, isOfMany).map { it to activity.getString(it.label(draft)) }
        view.removeAllViews()
        view.addView(activity.column {
            setPadding(0, activity.dp(8), 0, activity.dp(12))
            // In a single row, the longest names of so many would be too small to read.
            if (names.size > 5) activity.evenRows(names.map { (one, name) -> activity.choiceButton(name, one == tab) { show(one) } }, perRow = if (names.size > 6) 4 else 3).forEach(::addView)
            else addView(activity.choiceButtons(names, tab, radiusDp = 20, heightDp = 44, onPick = ::show))
        })
        view.addView(section.view)
    }

    private fun sectionOf(tab: MakerTab) = when (tab) {
        MakerTab.COLLAGE -> StickerCollageSection(activity, draft) { cell -> collages.askPart(cell, ::refresh) }
        MakerTab.SHAPE -> StickerShapeSection(activity, draft)
        MakerTab.LAYERS -> StickerLayersSection(activity, draft, layers)
        MakerTab.TONE -> StickerToneSection(activity, draft)
        MakerTab.EFFECT -> StickerEffectSection(activity, draft, layers::forEmoji)
        MakerTab.MOTION -> StickerMotionSection(activity, draft)
        MakerTab.SOUND -> StickerSoundSection(activity, draft, sounds)
        MakerTab.TEMPLATES -> StickerTemplatesSection(activity, draft, shown)
    }

    /** Shows the sound that was just added. */
    fun openSound() {
        if (section != null) show(MakerTab.SOUND)
    }

    fun pick(layer: Int) {
        val layers = section as? StickerLayersSection
        if (layers != null) return layers.pick(layer)
        draft.picked = layer
        show(MakerTab.LAYERS)
    }

    fun add(layer: StickerLayer) {
        if (section == null) {
            waiting = layer
            return
        }
        if (!draft.hasRoom) return
        draft.add(layer)
        pick(draft.picked)
    }

    /** For the letters of the text picked. */
    fun fillText(photo: LayerPicture) {
        draft.changeText { copy(look = look.copy(fill = TextFill.Photo(photo))) }
        (section as? StickerLayersSection)?.show()
    }
}
