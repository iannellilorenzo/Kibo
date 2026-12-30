package com.iannox.kibo.settings

import android.content.Intent
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_GLIDE_SAMPLES
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.learning.LearnedWordsActivity
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.subsectionSubtitle

internal fun SettingsActivity.createGlideCard(): SettingsCard {
    val trail = GlideTrailSection(this)
    val swipesRecorded = subsectionSubtitle()
    val tuning = GlideTuningSection(this, swipesRecorded).also { glideTuning = it }

    val body = column {
        addGroup(switchRow(R.string.page_glide, R.string.glide_typing_desc, GlideSettings.GLIDE_TYPING_ENABLED) { trail.refresh() })
        addGroup(
            switchRow(R.string.swipe_again, R.string.swipe_again_desc, GlideSettings.SWIPE_AGAIN),
            switchRow(R.string.revise_glide, R.string.revise_glide_desc, GlideSettings.REVISE_GLIDE)
        )

        addHeading(R.string.section_trail)
        addGroup(trail.view)

        addHeading(R.string.section_tuning)
        addGroup(
            switchRow(R.string.record_swipes, R.string.record_swipes_desc, LearningSettings.GLIDE_RECORDING),
            swipesRecorded,
            actionButton(getString(R.string.export_recorded_swipes)) {
                createFile("kibo_glide_samples.tsv", "text/tab-separated-values", REQ_EXPORT_GLIDE_SAMPLES)
            },
            actionButton(getString(R.string.manage_recorded_swipes)) { showRecordedSwipes() }
        )
        addGroup(tuning.view)
    }
    return lockableCard(
        title = R.string.page_glide,
        body = body,
        group = SettingsGroup.GLIDE,
        withPreview = true,
        refreshRows = trail::refresh
    )
}

internal fun SettingsActivity.showRecordedSwipes(misreadOnly: Boolean = false) = startActivity(
    Intent(this, LearnedWordsActivity::class.java)
        .putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true)
        .putExtra(LearnedWordsActivity.EXTRA_MISREAD_ONLY, misreadOnly)
)
