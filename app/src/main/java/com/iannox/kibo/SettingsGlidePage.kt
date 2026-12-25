package com.iannox.kibo

import android.content.Intent
import android.view.View
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_GLIDE_SAMPLES
import com.iannox.kibo.learning.LearnedWordsActivity

internal fun SettingsActivity.createGlideCard(): View {
    val trailStyle = titledSection(
        R.string.glide_trail_style, R.string.glide_trail_style_desc,
        segmentedSelector(
            KiboPrefs.GLIDE_TRAIL_STYLE,
            listOf(
                KiboPrefs.GLIDE_TRAIL_STYLE_TAPERED to getString(R.string.tapered),
                KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH to getString(R.string.smooth)
            )
        ),
        bottomDp = 6
    )
    val colorHint = subsectionSubtitle()
    val swatches = colorSwatches(R.string.trail_color, KiboPrefs.GLIDE_TRAIL_COLOR)
    val trailColor = titledSection(R.string.glide_trail_color, colorHint, swatches, bottomDp = 4)

    lateinit var showTrail: View
    fun refreshTrailRows() {
        val glideOn = KiboPrefs.GLIDE_TYPING_ENABLED.get(this)
        val trailOn = glideOn && KiboPrefs.GLIDE_TRAIL_ENABLED.get(this)
        val dynamic = KiboPrefs.isDynamicTheme(this)
        colorHint.text = getString(if (dynamic) R.string.color_from_material_you else R.string.trail_color_desc)
        showTrail.setTreeEnabled(glideOn)
        trailStyle.setTreeEnabled(trailOn)
        trailColor.setTreeEnabled(trailOn)
        if (trailOn && dynamic) swatches.setTreeEnabled(false)
    }
    showTrail = switchRow(R.string.show_glide_trail, R.string.show_glide_trail_desc, KiboPrefs.GLIDE_TRAIL_ENABLED) {
        refreshTrailRows()
    }
    refreshTrailRows()
    themeDependentRefreshers += ::refreshTrailRows

    val swipesRecorded = subsectionSubtitle()
    val tuning = GlideTuningSection(this, swipesRecorded).also { glideTuning = it }

    val body = column {
        addGroup(switchRow(R.string.page_glide, R.string.glide_typing_desc, KiboPrefs.GLIDE_TYPING_ENABLED) { refreshTrailRows() })
        addGroup(showTrail, trailStyle, trailColor)
        addGroup(
            switchRow(R.string.record_swipes, R.string.record_swipes_desc, KiboPrefs.GLIDE_RECORDING),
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
        icon = R.drawable.ic_set_gesture,
        summary = R.string.page_glide_summary,
        body = body,
        group = KiboPrefs.SettingsGroup.GLIDE,
        refreshRows = ::refreshTrailRows
    )
}

internal fun SettingsActivity.showRecordedSwipes(misreadOnly: Boolean = false) = startActivity(
    Intent(this, LearnedWordsActivity::class.java)
        .putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true)
        .putExtra(LearnedWordsActivity.EXTRA_MISREAD_ONLY, misreadOnly)
)
