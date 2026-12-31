package com.iannox.kibo.stickers.editor

import android.app.Activity
import com.iannox.kibo.R
import com.iannox.kibo.stickers.SoundFit
import com.iannox.kibo.stickers.SoundPicker
import com.iannox.kibo.stickers.soundFitRow
import com.iannox.kibo.stickers.soundTuneRows
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.slider
import com.iannox.kibo.ui.toggleRow

/** What the sticker sounds like: the video it is of, or something else. */
internal class StickerSoundSection(activity: Activity, draft: StickerDraft, private val picker: SoundPicker) : StickerSection(activity, draft) {
    init {
        refresh()
    }

    override fun refresh(): Unit = with(activity) {
        view.removeAllViews()
        val added = draft.added
        // One added is taken away instead, unless it was turned off with this.
        val hasSwitch = if (added == null) draft.hasOwnSound else !draft.clip.withSound
        if (hasSwitch) {
            view.addView(toggleRow(R.string.clip_sound, R.string.clip_sound_desc, materialSwitch(draft.clip.withSound) {
                draft.clip = draft.clip.copy(withSound = it)
                refresh()
            }).below(0))
        }
        val title = when {
            added != null -> R.string.sound_added
            draft.hasOwnSound -> R.string.sound_other
            else -> R.string.sound_add
        }
        view.addView(rowTitle(getString(title)).below(if (hasSwitch) 16 else 0))
        val canRecord = SoundPicker.canRecord(this)
        view.addView(rowSubtitle(getString(if (canRecord) R.string.sound_add_desc else R.string.sound_add_no_recorder), bottomDp = 10))
        val buttons = listOfNotNull(
            choiceButton(getString(R.string.sound_from_file), picked = false, onClick = picker::fromFile),
            if (canRecord) choiceButton(getString(R.string.sound_record), picked = false, onClick = picker::record) else null,
            if (added == null) null else choiceButton(getString(R.string.remove), picked = false) {
                draft.added = null
                refresh()
            }
        )
        view.addView(evenRows(buttons, perRow = buttons.size).single())
        if (!draft.clip.withSound) return@with
        if (added == null) {
            if (draft.hasOwnSound) view.addView(soundTuneRows(draft.clip.tune) { draft.clip = draft.clip.copy(tune = it) }.below(12))
            return@with
        }
        soundFitRow(draft.lastsMs ?: 0, added.lengthMs, added.fit) {
            changeFit { copy(cutsLonger = it.cutsLonger, repeatsShorter = it.repeatsShorter) }
        }?.let(view::addView)
        if (draft.canMix) {
            val own = HeldValue(0, 100, added.fit.ownPct) { pct -> changeFit { copy(ownPct = pct) } }
            view.addView(slider(R.string.sound_own, R.string.sound_own_desc, own, step = 5, display = { getString(R.string.percent, it) }).below(16))
        }
        view.addView(soundTuneRows(added.fit.tune) { changeFit { copy(tune = it) } }.below(12))
    }

    private fun changeFit(edit: SoundFit.() -> SoundFit) {
        draft.added = draft.added?.run { copy(fit = fit.edit()) }
    }
}
