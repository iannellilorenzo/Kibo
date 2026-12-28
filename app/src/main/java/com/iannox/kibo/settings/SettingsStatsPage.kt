package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Typeface
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.learning.WritingStats
import com.iannox.kibo.learning.WritingStats.Stat
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withButton
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What [WritingStats] counted, by period. */
internal fun SettingsActivity.createStatsCard(): View {
    val periods = listOf(
        1 to getString(R.string.stats_today),
        7 to getString(R.string.stats_week),
        30 to getString(R.string.stats_month),
        null to getString(R.string.stats_ever)
    )
    var days: Int? = 7
    val since = subsectionSubtitle()
    val rows = listOf(R.string.stats_words, R.string.stats_swiped, R.string.stats_picked, R.string.stats_kept, R.string.stats_undone)
        .map { it to textView("", 16f, Typeface.DEFAULT_BOLD) }
    val locale = resources.configuration.locales[0]
    val numbers = NumberFormat.getIntegerInstance(locale)
    val percents = NumberFormat.getPercentInstance(locale)

    fun refresh() {
        val stats = WritingStats.of(this, days)
        fun share(part: Int, whole: Int) =
            if (whole == 0) numbers.format(part) else "${numbers.format(part)}  ·  ${percents.format(part.toDouble() / whole)}"
        val words = stats.getValue(Stat.WORDS)
        val corrected = stats.getValue(Stat.CORRECTED)
        val undone = stats.getValue(Stat.UNDONE).coerceAtMost(corrected)
        val shown = listOf(
            numbers.format(words),
            share(stats.getValue(Stat.SWIPED).coerceAtMost(words), words),
            share(stats.getValue(Stat.PICKED).coerceAtMost(words), words),
            share(corrected - undone, corrected),
            share(undone, corrected)
        )
        for ((row, text) in rows.zip(shown)) row.second.text = text
        val from = WritingStats.since(this)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
        since.text = if (from == null) getString(R.string.stats_none) else getString(R.string.stats_since, from)
    }
    refresh()
    settingRowRefreshers += ::refresh

    fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.stats_clear))
            .setMessage(getString(R.string.stats_clear_message))
            .setPositiveButton(getString(R.string.reset)) { _, _ ->
                WritingStats.clear(this)
                refresh()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    return plainCard(R.string.page_stats, R.drawable.ic_set_stats, R.string.page_stats_summary, column {
        addGroup(
            choiceButtons(periods, initial = days, radiusDp = 20) {
                days = it
                refresh()
            },
            column {
                setPadding(0, dp(10), 0, 0)
                for ((label, value) in rows) addView(withButton(rowTitle(getString(label)).apply { layoutParams = stretched() }, value).apply {
                    setPadding(0, dp(7), 0, dp(7))
                })
            },
            since
        )
        addGroup(switchRow(R.string.writing_stats, R.string.writing_stats_desc, LearningSettings.WRITING_STATS))
        addGroup(actionButton(getString(R.string.stats_clear), accent = false, onClick = ::confirmClear))
    })
}
