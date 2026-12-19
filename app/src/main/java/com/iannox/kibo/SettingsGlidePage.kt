package com.iannox.kibo

import android.content.Intent
import android.icu.text.RelativeDateTimeFormatter
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_GLIDE_SAMPLES
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.learning.LearnedWordsActivity
import kotlin.math.roundToInt

internal fun SettingsActivity.createGlideCard(): View {
    val glideBody = verticalBody()
    val glideTrailStyleSection = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(6))
        addView(subsectionTitle(getString(R.string.glide_trail_style)))
        addView(subsectionSubtitle(getString(R.string.glide_trail_style_desc)))
        addView(createSegmentedSelector(
            options = listOf(
                KiboPrefs.GLIDE_TRAIL_STYLE_TAPERED to getString(R.string.tapered),
                KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH to getString(R.string.smooth)
            ),
            current = { KiboPrefs.GLIDE_TRAIL_STYLE.get(this@createGlideCard) }
        ) { styleVal ->
            KiboPrefs.GLIDE_TRAIL_STYLE.set(this@createGlideCard, styleVal)
        })
    }

    val glideTrailColorSubtitle = subsectionSubtitle("")
    val glideTrailSwatches = createColorSwatchRow(
        dialogTitle = getString(R.string.trail_color),
        current = { KiboPrefs.GLIDE_TRAIL_COLOR.get(this) },
        onPick = { KiboPrefs.GLIDE_TRAIL_COLOR.set(this, it) }
    )
    val glideTrailColorSection = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
        addView(subsectionTitle(getString(R.string.glide_trail_color)))
        addView(glideTrailColorSubtitle)
        addView(glideTrailSwatches)
    }

    lateinit var glideTrailRow: LinearLayout
    fun updateGlideTrailControlsState() {
        val glideOn = KiboPrefs.GLIDE_TYPING_ENABLED.get(this)
        val trailOn = glideOn && KiboPrefs.GLIDE_TRAIL_ENABLED.get(this)
        val isDynamicTheme = KiboPrefs.THEME_MODE.get(this) == KiboPrefs.THEME_DYNAMIC
        glideTrailColorSubtitle.text = if (isDynamicTheme) {
            getString(R.string.color_from_material_you)
        } else {
            getString(R.string.trail_color_desc)
        }
        setViewTreeEnabled(glideTrailRow, glideOn)
        setViewTreeEnabled(glideTrailStyleSection, trailOn)
        setViewTreeEnabled(glideTrailColorSection, trailOn)
        if (trailOn && isDynamicTheme) {
            setViewTreeEnabled(glideTrailSwatches, false)
        }
    }

    glideTrailRow = createBoolSettingSwitch(
        title = getString(R.string.show_glide_trail),
        subtitle = getString(R.string.show_glide_trail_desc),
        setting = KiboPrefs.GLIDE_TRAIL_ENABLED
    ) {
        updateGlideTrailControlsState()
    }

    glideBody.addView(createBoolSettingSwitch(
        title = getString(R.string.page_glide),
        subtitle = getString(R.string.glide_typing_desc),
        setting = KiboPrefs.GLIDE_TYPING_ENABLED
    ) {
        updateGlideTrailControlsState()
    })
    glideBody.addView(divider())
    glideBody.addView(glideTrailRow)
    glideBody.addView(glideTrailStyleSection)
    glideBody.addView(glideTrailColorSection)
    glideBody.addView(divider())
    updateGlideTrailControlsState()
    themeDependentRefreshers += { updateGlideTrailControlsState() }

    val recordingRow = createBoolSettingSwitch(
        title = getString(R.string.record_swipes),
        subtitle = getString(R.string.record_swipes_desc),
        setting = KiboPrefs.GLIDE_RECORDING
    )
    glideRecordingSwitch = recordingRow.findSwitch()
    glideBody.addView(recordingRow)
    glideSamplesSubtitle = subsectionSubtitle("")
    glideBody.addView(glideSamplesSubtitle)
    glideBody.addView(createActionButton(getString(R.string.export_recorded_swipes)) {
        val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/tab-separated-values"
            putExtra(Intent.EXTRA_TITLE, "kibo_glide_samples.tsv")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_EXPORT_GLIDE_SAMPLES)
    })
    glideBody.addView(createActionButton(getString(R.string.manage_recorded_swipes)) {
        startActivity(Intent(this, LearnedWordsActivity::class.java).putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true))
    })
    glideBody.addView(divider())
    glideBody.addView(createGlideTuningSection())

    return createLockableGroupCard(
        title = R.string.page_glide,
        icon = R.drawable.ic_set_gesture,
        summary = R.string.page_glide_summary,
        body = glideBody,
        group = KiboPrefs.SettingsGroup.GLIDE,
        onApplyExtraState = { locked -> if (!locked) updateGlideTrailControlsState() }
    )
}

/** "5 minutes ago" in the app's language: DateUtils would use the phone's. */
private fun SettingsActivity.timeAgo(at: Long): String {
    val minutes = ((System.currentTimeMillis() - at) / 60_000).coerceAtLeast(1)
    val (count, unit) = when {
        minutes < 60 -> minutes to RelativeDateTimeFormatter.RelativeUnit.MINUTES
        minutes < 24 * 60 -> minutes / 60 to RelativeDateTimeFormatter.RelativeUnit.HOURS
        else -> minutes / (24 * 60) to RelativeDateTimeFormatter.RelativeUnit.DAYS
    }
    return RelativeDateTimeFormatter.getInstance(resources.configuration.locales[0])
        .format(count.toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit)
}

/**
 * Fits glide decoding to the recorded swipes, on demand or by itself every
 * [GlideTuner.RETUNE_EVERY] new swipes. What it says, and the notices after a run, are meant
 * to answer "did it help?" and "what do I do next?" without opening anything else.
 */
private fun SettingsActivity.createGlideTuningSection(): View {
    val section = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, 0)
    }
    val status = subsectionSubtitle("")
    val percent = { share: Float -> "${(share * 100).roundToInt()}%" }
    var recorded: Int? = null
    lateinit var tune: Button
    lateinit var reset: Button
    lateinit var review: Button

    fun render() {
        val fit = KiboPrefs.getGlideCalibrationResult(this)
        val running = GlideTuner.isRunning
        tune.isEnabled = !running
        tune.alpha = if (running) 0.5f else 1f
        tune.text = getString(if (running) R.string.glide_tuning else R.string.glide_tune)
        reset.visibility = if (!running && fit != null && fit.spec.isNotEmpty()) View.VISIBLE else View.GONE
        // As of the last replay: after a tuning run, or the last visit to the Swipes tab.
        val misread = KiboPrefs.GLIDE_MISREAD_WORDS.get(this)
        review.visibility = if (!running && misread > 0) View.VISIBLE else View.GONE
        review.text = resources.getQuantityString(R.plurals.review_misread_words, misread, misread)
        val count = recorded
        status.text = when {
            running -> getString(R.string.glide_tuning_running)
            fit != null -> {
                val at = KiboPrefs.getGlideTunedAt(this)
                val byItself = KiboPrefs.wasGlideTunedAutomatically(this)
                val how = getString(if (byItself) R.string.glide_retuned_by_itself else R.string.glide_last_tuned)
                val whenText = if (at > 0) " " + timeAgo(at) else ""
                val outcome = when {
                    !fit.changed && fit.spec.isNotEmpty() ->
                        getString(R.string.glide_kept_tuning, percent(fit.after))
                    !fit.changed -> getString(R.string.glide_kept_default, percent(fit.after))
                    fit.spec.isEmpty() ->
                        getString(R.string.glide_back_to_default, percent(fit.current), percent(fit.after))
                    else -> getString(R.string.glide_improved, percent(fit.current), percent(fit.after))
                }
                getString(R.string.glide_tuned_summary, how + whenText, fit.swipes, outcome)
            }
            count != null && count < GlideTuner.MIN_SWIPES ->
                getString(R.string.glide_needs_swipes, GlideTuner.MIN_SWIPES, count) +
                    if (KiboPrefs.GLIDE_RECORDING.get(this)) "" else " " + getString(R.string.glide_turn_on_recording)
            else -> getString(R.string.glide_tuning_desc)
        }
    }

    fun refreshCount() {
        val appCtx = applicationContext
        Thread {
            val n = GlideSampleRecorder.count(appCtx)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                recorded = n
                glideSamplesSubtitle?.text = resources.getQuantityString(R.plurals.swipes_recorded, n, n)
                render()
            }
        }.start()
    }

    fun report(outcome: GlideTuner.Outcome) {
        when (outcome) {
            is GlideTuner.Outcome.NotEnough -> showNotice(
                getString(R.string.glide_not_enough_layout, GlideTuner.MIN_SWIPES, outcome.recorded),
                title = getString(R.string.glide_not_enough_layout_title)
            )
            GlideTuner.Outcome.Busy -> showNotice(
                getString(R.string.glide_already_tuning)
            )
            is GlideTuner.Outcome.Done -> {
                val fit = outcome.fit
                when {
                    !fit.changed -> showNotice(
                        getString(R.string.glide_nothing_changed, percent(fit.current)),
                        title = getString(R.string.glide_nothing_changed_title)
                    )
                    fit.spec.isEmpty() -> showNotice(
                        getString(R.string.glide_default_better, percent(fit.after), percent(fit.current)),
                        title = getString(R.string.glide_back_to_default_title)
                    )
                    else -> showNotice(
                        getString(R.string.glide_tuned_result, percent(fit.current), percent(fit.after)),
                        NoticeTone.SUCCESS,
                        title = getString(R.string.glide_tuned_title)
                    )
                }
            }
        }
    }

    tune = createActionButton(getString(R.string.glide_tune)) {
        val count = recorded
        if (count != null && count < GlideTuner.MIN_SWIPES) {
            val recording = KiboPrefs.GLIDE_RECORDING.get(this)
            showNotice(
                getString(
                    if (recording) R.string.glide_too_few_keep_swiping else R.string.glide_too_few_turn_on,
                    GlideTuner.MIN_SWIPES,
                    count
                ),
                title = getString(R.string.glide_too_few_title),
                actionLabel = if (recording) null else getString(R.string.turn_on),
                action = {
                    glideRecordingSwitch?.isChecked = true
                    render()
                }
            )
            return@createActionButton
        }
        GlideTuner.tune(this) { outcome ->
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                refreshCount()
                render()
                report(outcome)
            }
        }
        render()
    }
    review = createActionButton("") {
        startActivity(
            Intent(this, LearnedWordsActivity::class.java)
                .putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true)
                .putExtra(LearnedWordsActivity.EXTRA_MISREAD_ONLY, true)
        )
    }.apply {
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(24, uiColor(R.color.key_action_bg))
    }
    reset = createActionButton(getString(R.string.glide_back_to_default_title)) {
        val previous = KiboPrefs.getGlideCalibrationResult(this)
        val previousAt = KiboPrefs.getGlideTunedAt(this)
        val previousAuto = KiboPrefs.wasGlideTunedAutomatically(this)
        KiboPrefs.setGlideCalibration(this, null)
        render()
        showNotice(
            getString(R.string.glide_reset_done),
            actionLabel = getString(R.string.undo),
            action = {
                KiboPrefs.setGlideCalibration(this, previous, previousAuto, previousAt)
                render()
            }
        )
    }.apply {
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(24, uiColor(R.color.key_action_bg))
    }
    section.addView(subsectionTitle(getString(R.string.personal_tuning)))
    section.addView(status)
    section.addView(tune)
    section.addView(reset)
    section.addView(review)
    section.addView(createBoolSettingSwitch(
        title = getString(R.string.keep_tuning),
        subtitle = getString(R.string.keep_tuning_desc, GlideTuner.RETUNE_EVERY),
        setting = KiboPrefs.GLIDE_AUTO_TUNE
    ))
    render()
    // onResume counts, also after the keyboard recorded more or retuned while Settings was away.
    refreshGlideTuning = ::refreshCount
    return section
}
