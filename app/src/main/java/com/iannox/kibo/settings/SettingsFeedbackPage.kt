package com.iannox.kibo.settings

import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.titledSection

internal fun SettingsActivity.createFeedbackCard(): SettingsCard {
    val rows = DependentRows()
    fun ofVibration(row: View) = rows.add(row) { FeedbackSettings.HAPTIC_ENABLED.get(this) }
    fun ofSound(row: View) = rows.add(row) { FeedbackSettings.KEY_SOUND.get(this) }
    return lockableCard(
        title = R.string.page_feedback,
        body = column {
            addHeading(R.string.section_vibration)
            addGroup(switchRow(R.string.haptic_feedback, R.string.haptic_feedback_desc, FeedbackSettings.HAPTIC_ENABLED) { rows.refresh() })
            addGroup(ofVibration(switchRow(R.string.haptic_mute_dnd, R.string.haptic_mute_dnd_desc, FeedbackSettings.HAPTIC_MUTE_DND)))
            addGroup(ofVibration(switchRow(R.string.haptic_mute_vibrate, R.string.haptic_mute_vibrate_desc, FeedbackSettings.HAPTIC_MUTE_VIBRATE)))
            addGroup(ofVibration(switchRow(R.string.haptic_mute_silent, R.string.haptic_mute_silent_desc, FeedbackSettings.HAPTIC_MUTE_SILENT)))

            addHeading(R.string.section_sound)
            addGroup(switchRow(R.string.key_press_sound, R.string.key_press_sound_desc, FeedbackSettings.KEY_SOUND) { rows.refresh() })
            addGroup(ofSound(titledSection(R.string.key_sound_kind, R.string.key_sound_kind_desc, createSoundButtons(), bottomDp = 6)))
            addGroup(ofSound(sliderRow(R.string.key_sound_volume, R.string.key_sound_volume_desc, FeedbackSettings.KEY_SOUND_VOLUME_PCT, "%")))
        },
        group = SettingsGroup.FEEDBACK,
        refreshRows = rows::refresh
    )
}

/** Each is heard as it is picked. */
private fun SettingsActivity.createSoundButtons(): View {
    val rows = column()
    val kinds = KeySounds.all(this)
    fun fill() {
        rows.removeAllViews()
        val picked = FeedbackSettings.KEY_SOUND_KIND.get(this)
        evenRows(kinds.map { (kind, name) ->
            choiceButton(name, kind == picked) {
                FeedbackSettings.KEY_SOUND_KIND.set(this, kind)
                KeySounds.preview(this, kind, FeedbackSettings.KEY_SOUND_VOLUME_PCT.get(this) / 100f)
                fill()
            }
        }).forEach(rows::addView)
    }
    fill()
    val names = kinds.toMap()
    changeables.add(FeedbackSettings.KEY_SOUND_KIND, getString(R.string.key_sound_kind), { names[it].orEmpty() }) {
        FeedbackSettings.KEY_SOUND_KIND.set(this, it)
        fill()
    }
    return rows
}
