package com.iannox.kibo.settings

import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.emptyListLabel
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle

/** Only what the user changed, page by page: a tap goes where it is changed, a button puts it back as Kibo came. */
internal class ChangedSection(private val activity: SettingsActivity) {
    val body = activity.column()
    private val fill = Runnable { fill() }

    init {
        activity.settingRowRefreshers += { if (body.isShown) fillSoon() }
    }

    /** The pages say what they let change as they are made: those never opened are made now, and the list grows with them. */
    fun onShown() {
        fill()
        activity.pages.makeAhead(onMade = ::fillSoon)
    }

    /** Once for all that changes together, and not under the finger that is changing it. */
    private fun fillSoon() {
        body.removeCallbacks(fill)
        body.post(fill)
    }

    private fun fill() {
        body.removeAllViews()
        val changed = activity.changeables.changed()
        for (section in activity.pages.all) {
            val rows = changed[section.key] ?: continue
            val locked = SettingsGroup.entries.any { it.name == section.key && it.isLocked(activity) }
            body.addHeading(section.title)
            val warning = if (locked) activity.subsectionSubtitle(activity.getString(R.string.changed_locked)) else null
            body.addGroup(*(listOfNotNull(warning) + rows.map { createRow(it, section, locked) }).toTypedArray())
        }
        if (body.childCount == 0) {
            val text = if (activity.pages.all.all { it.isMade }) R.string.changed_none else R.string.changed_looking
            body.addView(activity.emptyListLabel(activity.getString(text)))
        }
    }

    private fun createRow(changed: Changeable, section: SettingsSection, locked: Boolean): View = activity.row {
        background = activity.rippleBackground(14)
        setPadding(0, dp(6), 0, dp(6))
        addView(activity.column {
            layoutParams = stretched().apply { marginEnd = dp(12) }
            addView(activity.rowTitle(changed.title))
            addView(activity.rowSubtitle(changed.describe()))
        })
        if (!locked) addView(activity.iconButton(R.drawable.ic_tb_undo, activity.getString(R.string.changed_restore, changed.title), changed.restore))
        setOnClickListener { activity.pages.open(section.title) }
    }
}
