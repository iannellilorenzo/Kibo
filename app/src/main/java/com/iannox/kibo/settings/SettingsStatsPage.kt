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
    val table = StatsTable(this)
    settingRowRefreshers += table::refresh
    return plainCard("STATS", R.string.page_stats, R.drawable.ic_set_stats, R.string.page_stats_summary, column {
        addGroup(table.createPeriods(), table.view, table.since)
        addGroup(switchRow(R.string.writing_stats, R.string.writing_stats_desc, LearningSettings.WRITING_STATS))
        addGroup(actionButton(getString(R.string.stats_clear), accent = false) { confirmClear(table) })
    })
}

private fun SettingsActivity.confirmClear(table: StatsTable) {
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.stats_clear))
        .setMessage(getString(R.string.stats_clear_message))
        .setPositiveButton(getString(R.string.reset)) { _, _ ->
            WritingStats.clear(this)
            table.refresh()
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

private class StatsTable(private val page: SettingsActivity) {
    private var days: Int? = 7
    private val rows = listOf(R.string.stats_words, R.string.stats_swiped, R.string.stats_picked, R.string.stats_kept, R.string.stats_undone)
        .map { it to page.textView("", 16f, Typeface.DEFAULT_BOLD) }
    private val locale = page.resources.configuration.locales[0]
    private val numbers = NumberFormat.getIntegerInstance(locale)
    private val percents = NumberFormat.getPercentInstance(locale)

    val view = page.column {
        setPadding(0, page.dp(10), 0, 0)
        for ((label, value) in rows) {
            val title = page.rowTitle(page.getString(label)).apply { layoutParams = stretched() }
            addView(page.withButton(title, value).apply { setPadding(0, page.dp(7), 0, page.dp(7)) })
        }
    }
    val since = page.subsectionSubtitle()

    init {
        refresh()
    }

    fun createPeriods() = page.choiceButtons(
        listOf(
            1 to page.getString(R.string.stats_today),
            7 to page.getString(R.string.stats_week),
            30 to page.getString(R.string.stats_month),
            null to page.getString(R.string.stats_ever)
        ), initial = days, radiusDp = 20
    ) {
        days = it
        refresh()
    }

    fun refresh() {
        val stats = WritingStats.of(page, days)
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
        val from = WritingStats.since(page)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
        since.text = if (from == null) page.getString(R.string.stats_none) else page.getString(R.string.stats_since, from)
    }

    private fun share(part: Int, whole: Int) =
        if (whole == 0) numbers.format(part) else "${numbers.format(part)}  ·  ${percents.format(part.toDouble() / whole)}"
}
