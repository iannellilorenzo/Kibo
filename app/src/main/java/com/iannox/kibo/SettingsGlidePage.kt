package com.iannox.kibo

import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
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
        addView(subsectionTitle("Glide trail style"))
        addView(subsectionSubtitle("Tapered narrows toward your fingertip, Smooth keeps a uniform stroke"))
        addView(createSegmentedSelector(
            options = listOf(
                KiboPrefs.GLIDE_TRAIL_STYLE_TAPERED to "Tapered",
                KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH to "Smooth"
            ),
            current = { KiboPrefs.GLIDE_TRAIL_STYLE.get(this@createGlideCard) }
        ) { styleVal ->
            KiboPrefs.GLIDE_TRAIL_STYLE.set(this@createGlideCard, styleVal)
        })
    }

    val glideTrailColorSubtitle = subsectionSubtitle("")
    val glideTrailSwatches = createColorSwatchRow(
        dialogTitle = "Trail color",
        current = { KiboPrefs.GLIDE_TRAIL_COLOR.get(this) },
        onPick = { KiboPrefs.GLIDE_TRAIL_COLOR.set(this, it) }
    )
    val glideTrailColorSection = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(4))
        addView(subsectionTitle("Glide trail color"))
        addView(glideTrailColorSubtitle)
        addView(glideTrailSwatches)
    }

    lateinit var glideTrailRow: LinearLayout
    fun updateGlideTrailControlsState() {
        val glideOn = KiboPrefs.GLIDE_TYPING_ENABLED.get(this)
        val trailOn = glideOn && KiboPrefs.GLIDE_TRAIL_ENABLED.get(this)
        val isDynamicTheme = KiboPrefs.THEME_MODE.get(this) == KiboPrefs.THEME_DYNAMIC
        glideTrailColorSubtitle.text = if (isDynamicTheme) {
            "Inherited automatically from Material You wallpaper palette"
        } else {
            "Choose trail color for static Dark, AMOLED, and Light themes"
        }
        setViewTreeEnabled(glideTrailRow, glideOn)
        setViewTreeEnabled(glideTrailStyleSection, trailOn)
        setViewTreeEnabled(glideTrailColorSection, trailOn)
        if (trailOn && isDynamicTheme) {
            setViewTreeEnabled(glideTrailSwatches, false)
        }
    }

    glideTrailRow = createSwitchRow(
        title = "Show glide trail",
        subtitle = "Render a fading accent trail along your swipe path",
        initialValue = KiboPrefs.GLIDE_TRAIL_ENABLED.get(this)
    ) { checked ->
        KiboPrefs.GLIDE_TRAIL_ENABLED.set(this, checked)
        updateGlideTrailControlsState()
    }

    glideBody.addView(createSwitchRow(
        title = "Glide typing",
        subtitle = "Slide across letters to type whole words continuously",
        initialValue = KiboPrefs.GLIDE_TYPING_ENABLED.get(this)
    ) { checked ->
        KiboPrefs.GLIDE_TYPING_ENABLED.set(this, checked)
        updateGlideTrailControlsState()
    })
    glideBody.addView(divider())
    glideBody.addView(glideTrailRow)
    glideBody.addView(glideTrailStyleSection)
    glideBody.addView(glideTrailColorSection)
    glideBody.addView(divider())
    updateGlideTrailControlsState()
    themeDependentRefreshers += { updateGlideTrailControlsState() }

    val recordingRow = createSwitchRow(
        title = "Record swipes for tuning",
        subtitle = "Keep your swipes with the word you kept, to tune glide typing to you. Never in password or incognito fields",
        initialValue = KiboPrefs.GLIDE_RECORDING.get(this)
    ) { checked ->
        KiboPrefs.GLIDE_RECORDING.set(this, checked)
    }
    glideRecordingSwitch = recordingRow.findSwitch()
    glideBody.addView(recordingRow)
    glideSamplesSubtitle = subsectionSubtitle("")
    glideBody.addView(glideSamplesSubtitle)
    glideBody.addView(createActionButton("Export recorded swipes") {
        val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/tab-separated-values"
            putExtra(Intent.EXTRA_TITLE, "kibo_glide_samples.tsv")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(picker, REQ_EXPORT_GLIDE_SAMPLES)
    })
    glideBody.addView(createActionButton("Manage recorded swipes") {
        startActivity(Intent(this, LearnedWordsActivity::class.java).putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true))
    })
    glideBody.addView(divider())
    glideBody.addView(createGlideTuningSection())

    return createLockableGroupCard(
        groupTitle = "Glide typing",
        icon = R.drawable.ic_set_gesture,
        summary = "Swipe to type, the trail it draws",
        body = glideBody,
        group = KiboPrefs.SettingsGroup.GLIDE,
        onApplyExtraState = { locked -> if (!locked) updateGlideTrailControlsState() }
    )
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
        tune.text = if (running) "Tuning\u2026" else "Tune to my swipes"
        reset.visibility = if (!running && fit != null && fit.spec.isNotEmpty()) View.VISIBLE else View.GONE
        // As of the last replay: after a tuning run, or the last visit to the Swipes tab.
        val misread = KiboPrefs.GLIDE_MISREAD_WORDS.get(this)
        review.visibility = if (!running && misread > 0) View.VISIBLE else View.GONE
        review.text = if (misread == 1) "Review the word Kibo misreads" else "Review $misread words Kibo misreads"
        val count = recorded
        status.text = when {
            running -> "Tuning\u2026 about a minute. You can keep using the keyboard meanwhile."
            fit != null -> {
                val at = KiboPrefs.getGlideTunedAt(this)
                val how = if (KiboPrefs.wasGlideTunedAutomatically(this)) "Retuned by itself" else "Last tuned"
                val whenText = if (at > 0) " " + DateUtils.getRelativeTimeSpanString(
                    at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
                ).toString().replaceFirstChar { it.lowercase() } else ""
                val outcome = when {
                    !fit.changed && fit.spec.isNotEmpty() ->
                        "the tuning in use still read them best, ${percent(fit.after)} right at the first guess"
                    !fit.changed -> "the default settings read them best, ${percent(fit.after)} right at the first guess"
                    fit.spec.isEmpty() ->
                        "the default settings read them better, so Kibo went back to them " +
                            "(${percent(fit.current)} \u2192 ${percent(fit.after)} right at the first guess)"
                    else -> "right at the first guess ${percent(fit.current)} \u2192 ${percent(fit.after)} of the time"
                }
                "$how$whenText, on ${fit.swipes} swipes: $outcome."
            }
            count != null && count < GlideTuner.MIN_SWIPES ->
                "Kibo can learn where your finger lands and how you swipe. It needs ${GlideTuner.MIN_SWIPES} " +
                    "recorded swipes: $count so far." +
                    if (KiboPrefs.GLIDE_RECORDING.get(this)) "" else " Turn on Record swipes for tuning above."
            else -> "Kibo can learn where your finger lands and how you swipe, from your recorded swipes."
        }
    }

    fun refreshCount() {
        val appCtx = applicationContext
        Thread {
            val n = GlideSampleRecorder.count(appCtx)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                recorded = n
                glideSamplesSubtitle?.text = "$n swipes recorded"
                render()
            }
        }.start()
    }

    fun report(outcome: GlideTuner.Outcome) {
        when (outcome) {
            is GlideTuner.Outcome.NotEnough -> showNotice(
                "Tuning uses only swipes drawn on the keyboard as it is now, in the same layout and " +
                    "orientation, and needs ${GlideTuner.MIN_SWIPES} of them. ${outcome.recorded} are recorded in all.",
                title = "Not enough swipes on this layout"
            )
            GlideTuner.Outcome.Busy -> showNotice(
                "Kibo is already tuning in the background. The result will show here when it is done."
            )
            is GlideTuner.Outcome.Done -> {
                val fit = outcome.fit
                when {
                    !fit.changed -> showNotice(
                        "Your current settings already read your swipes best: right at the first guess " +
                            "${percent(fit.current)} of the time. Nothing was changed.",
                        title = "Nothing to improve"
                    )
                    fit.spec.isEmpty() -> showNotice(
                        "On your recent swipes the default settings read better (${percent(fit.after)} " +
                            "against ${percent(fit.current)}), so Kibo went back to them.",
                        title = "Back to the default settings"
                    )
                    else -> showNotice(
                        "Right at the first guess ${percent(fit.current)} \u2192 ${percent(fit.after)} of the time, " +
                            "on swipes kept aside to check.",
                        NoticeTone.SUCCESS,
                        title = "Glide typing tuned to you"
                    )
                }
            }
        }
    }

    tune = createActionButton("Tune to my swipes") {
        val count = recorded
        if (count != null && count < GlideTuner.MIN_SWIPES) {
            val recording = KiboPrefs.GLIDE_RECORDING.get(this)
            showNotice(
                "Tuning needs ${GlideTuner.MIN_SWIPES} recorded swipes and there are $count. " +
                    if (recording) "Keep swiping as usual and try again later."
                    else "Turn on recording, then swipe as usual for a while.",
                title = "Not enough swipes yet",
                actionLabel = if (recording) null else "Turn on",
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
    reset = createActionButton("Back to the default settings") {
        val previous = KiboPrefs.getGlideCalibrationResult(this)
        val previousAt = KiboPrefs.getGlideTunedAt(this)
        val previousAuto = KiboPrefs.wasGlideTunedAutomatically(this)
        KiboPrefs.setGlideCalibration(this, null)
        render()
        showNotice(
            "Glide typing is back to its default settings.",
            actionLabel = "Undo",
            action = {
                KiboPrefs.setGlideCalibration(this, previous, previousAuto, previousAt)
                render()
            }
        )
    }.apply {
        setTextColor(uiColor(R.color.key_text))
        background = rippleBackground(24, uiColor(R.color.key_action_bg))
    }
    section.addView(subsectionTitle("Personal tuning"))
    section.addView(status)
    section.addView(tune)
    section.addView(reset)
    section.addView(review)
    section.addView(createSwitchRow(
        title = "Keep tuning as you swipe",
        subtitle = "Every ${GlideTuner.RETUNE_EVERY} new swipes, while the keyboard is hidden. A new tuning " +
            "replaces the one in use only if it reads your swipes better",
        initialValue = KiboPrefs.GLIDE_AUTO_TUNE.get(this)
    ) { checked ->
        KiboPrefs.GLIDE_AUTO_TUNE.set(this, checked)
    })
    render()
    // onResume counts, also after the keyboard recorded more or retuned while Settings was away.
    refreshGlideTuning = ::refreshCount
    return section
}
