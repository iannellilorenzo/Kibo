package com.iannox.kibo.settings

import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.view.View
import android.widget.TextView
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.ifStillOpen
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.titledSection
import kotlin.math.roundToInt

/**
 * Fits glide decoding to the recorded swipes, on demand or by itself every
 * [GlideTuner.RETUNE_EVERY] new swipes. What it says, and the notices after a run, are meant
 * to answer "did it help?" and "what do I do next?" without opening anything else.
 */
internal class GlideTuningSection(private val activity: SettingsActivity, private val swipesRecorded: TextView) {
    /** Null until the first count is in. */
    private var recorded: Int? = null

    private val status = activity.subsectionSubtitle()
    private val tune = activity.actionButton(activity.getString(R.string.glide_tune), onClick = ::startTuning)
    private val reset = activity.actionButton(
        activity.getString(R.string.glide_back_to_default_title), accent = false, onClick = ::backToDefault
    )
    private val review = activity.actionButton("", accent = false) { activity.showRecordedSwipes(misreadOnly = true) }

    val view: View = activity.titledSection(
        R.string.personal_tuning, status,
        tune, reset, review,
        activity.switchRow(
            R.string.keep_tuning,
            activity.getString(R.string.keep_tuning_desc, GlideTuner.RETUNE_EVERY),
            LearningSettings.GLIDE_AUTO_TUNE
        )
    )

    init {
        render()
    }

    /** Counts again: the keyboard may have recorded more, or retuned, while Settings was away. */
    fun refresh() {
        val context = activity.applicationContext
        // The recordings file runs to megabytes: counting it on the main thread would stall the screen.
        activity.inBackground({ GlideSampleRecorder.count(context) }) { count ->
            if (count == null) return@inBackground
            recorded = count
            swipesRecorded.text = activity.resources.getQuantityString(R.plurals.swipes_recorded, count, count)
            render()
        }
    }

    private fun render() {
        val fit = LearningSettings.getGlideCalibrationResult(activity)
        val running = GlideTuner.isRunning
        tune.isEnabled = !running
        tune.alpha = if (running) 0.5f else 1f
        tune.text = activity.getString(if (running) R.string.glide_tuning else R.string.glide_tune)
        reset.isVisible = !running && fit != null && fit.spec.isNotEmpty()
        // As of the last replay: after a tuning run, or the last visit to the Swipes tab.
        val misread = LearningSettings.GLIDE_MISREAD_WORDS.get(activity)
        review.isVisible = !running && misread > 0
        review.text = activity.resources.getQuantityString(R.plurals.review_misread_words, misread, misread)
        status.text = when {
            running -> activity.getString(R.string.glide_tuning_running)
            fit != null -> describe(fit)
            tooFewSwipes() -> needsSwipes()
            else -> activity.getString(R.string.glide_tuning_desc)
        }
    }

    private fun tooFewSwipes() = recorded.let { it != null && it < GlideTuner.MIN_SWIPES }

    private fun needsSwipes(): String {
        val needed = activity.getString(R.string.glide_needs_swipes, GlideTuner.MIN_SWIPES, recorded)
        return if (LearningSettings.GLIDE_RECORDING.get(activity)) needed
        else needed + " " + activity.getString(R.string.glide_turn_on_recording)
    }

    private fun describe(fit: KrustBridge.GlideFit): String {
        val byItself = LearningSettings.wasGlideTunedAutomatically(activity)
        val how = activity.getString(if (byItself) R.string.glide_retuned_by_itself else R.string.glide_last_tuned)
        val at = LearningSettings.getGlideTunedAt(activity)
        val outcome = when (TuningResult.of(fit)) {
            TuningResult.KEPT_TUNING -> activity.getString(R.string.glide_kept_tuning, percent(fit.after))
            TuningResult.KEPT_DEFAULT -> activity.getString(R.string.glide_kept_default, percent(fit.after))
            TuningResult.BACK_TO_DEFAULT -> activity.getString(R.string.glide_back_to_default, percent(fit.current), percent(fit.after))
            TuningResult.IMPROVED -> activity.getString(R.string.glide_improved, percent(fit.current), percent(fit.after))
        }
        return activity.getString(R.string.glide_tuned_summary, if (at > 0) "$how ${timeAgo(at)}" else how, fit.swipes, outcome)
    }

    private fun startTuning() {
        if (tooFewSwipes()) {
            askForSwipes()
            return
        }
        GlideTuner.tune(activity) { outcome ->
            activity.ifStillOpen {
                refresh()
                render()
                report(outcome)
            }
        }
        render()
    }

    private fun askForSwipes() {
        val recording = LearningSettings.GLIDE_RECORDING.get(activity)
        val message = if (recording) R.string.glide_too_few_keep_swiping else R.string.glide_too_few_turn_on
        activity.showNotice(
            activity.getString(message, GlideTuner.MIN_SWIPES, recorded),
            title = activity.getString(R.string.glide_too_few_title),
            actionLabel = if (recording) null else activity.getString(R.string.turn_on),
            action = {
                LearningSettings.GLIDE_RECORDING.set(activity, true)
                render()
            }
        )
    }

    private fun backToDefault() {
        val previous = LearningSettings.getGlideCalibrationResult(activity)
        val previousAt = LearningSettings.getGlideTunedAt(activity)
        val previousAuto = LearningSettings.wasGlideTunedAutomatically(activity)
        LearningSettings.setGlideCalibration(activity, null)
        render()
        activity.showNotice(
            activity.getString(R.string.glide_reset_done),
            actionLabel = activity.getString(R.string.undo),
            action = {
                LearningSettings.setGlideCalibration(activity, previous, previousAuto, previousAt)
                render()
            }
        )
    }

    private fun report(outcome: GlideTuner.Outcome) = when (outcome) {
        is GlideTuner.Outcome.NotEnough -> activity.showNotice(
            activity.getString(R.string.glide_not_enough_layout, GlideTuner.MIN_SWIPES, outcome.recorded),
            title = activity.getString(R.string.glide_not_enough_layout_title)
        )
        GlideTuner.Outcome.Busy -> activity.showNotice(activity.getString(R.string.glide_already_tuning))
        is GlideTuner.Outcome.Done -> report(outcome.fit)
    }

    private fun report(fit: KrustBridge.GlideFit) = when (TuningResult.of(fit)) {
        TuningResult.KEPT_TUNING, TuningResult.KEPT_DEFAULT -> activity.showNotice(
            activity.getString(R.string.glide_nothing_changed, percent(fit.current)),
            title = activity.getString(R.string.glide_nothing_changed_title)
        )
        TuningResult.BACK_TO_DEFAULT -> activity.showNotice(
            activity.getString(R.string.glide_default_better, percent(fit.after), percent(fit.current)),
            title = activity.getString(R.string.glide_back_to_default_title)
        )
        TuningResult.IMPROVED -> activity.showNotice(
            activity.getString(R.string.glide_tuned_result, percent(fit.current), percent(fit.after)),
            NoticeTone.SUCCESS,
            title = activity.getString(R.string.glide_tuned_title)
        )
    }

    private fun percent(share: Float) = "${(share * 100).roundToInt()}%"

    /** "5 minutes ago" in the app's language: DateUtils would use the phone's. */
    private fun timeAgo(at: Long): String {
        val ago = Ago.of(System.currentTimeMillis() - at)
        val unit = when (ago.unit) {
            Ago.Unit.MINUTES -> RelativeUnit.MINUTES
            Ago.Unit.HOURS -> RelativeUnit.HOURS
            Ago.Unit.DAYS -> RelativeUnit.DAYS
        }
        return RelativeDateTimeFormatter.getInstance(activity.resources.configuration.locales[0])
            .format(ago.count.toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit)
    }
}
