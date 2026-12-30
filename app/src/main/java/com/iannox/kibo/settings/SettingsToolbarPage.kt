package com.iannox.kibo.settings

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.EditorTool
import com.iannox.kibo.keyboard.KeyGestures
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.keyboard.ToolbarConfig
import com.iannox.kibo.keyboard.ToolbarItem
import com.iannox.kibo.keyboard.ToolbarTool
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.DragReorder
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledChoice
import com.iannox.kibo.ui.uiColor

internal fun SettingsActivity.createToolbarCustomizationCard(): SettingsCard {
    val undoSlideRow = switchRow(R.string.toolbar_undo_slide, R.string.toolbar_undo_slide_desc, KeyboardSettings.TOOLBAR_UNDO_SLIDE)
    val overflow = titledChoice(R.string.toolbar_overflow, R.string.toolbar_overflow_desc, settingButtons(
        R.string.toolbar_overflow, KeyboardSettings.TOOLBAR_MULTI_ROW,
        listOf(false to getString(R.string.toolbar_scrollable), true to getString(R.string.toolbar_multi_row))
    ))
    val reorderHint = textView(getString(R.string.toolbar_reorder_hint), 13f) {
        alpha = 0.7f
        setPadding(0, 0, 0, dp(10))
    }
    val tools = createToolLists()
    changeables.addArranged(ToolbarConfig.KEY, SettingsGroup.TOOLBAR, R.string.toolbar_tools) {
        arrangedIf(ToolbarConfig.items(this).map { it.tool to it.enabled } != ToolbarConfig.ALL_TOOLS.map { it to it.startsOn })
    }
    changeables.addArranged(ToolbarConfig.KEY_BY_APP, SettingsGroup.TOOLBAR, R.string.toolbar_tools_by_app) {
        ToolbarConfig.apps(this).takeIf { it.isNotEmpty() }?.joinToString(transform = ::appName)
    }
    changeables.addArranged(ToolbarConfig.KEY_HELD, SettingsGroup.TOOLBAR, R.string.toolbar_tools_held) { arrangedIf(ToolbarConfig.changesHeld(this)) }

    lateinit var sharedRow: View
    lateinit var holdRow: View
    val overPanelsRow = switchRow(R.string.toolbar_over_panels, R.string.toolbar_over_panels_desc, KeyboardSettings.TOOLBAR_OVER_PANELS)
    fun refreshRows() {
        val toolbarOn = KeyboardSettings.TOOLBAR_ENABLED.get(this)
        sharedRow.setTreeEnabled(toolbarOn)
        holdRow.setTreeEnabled(toolbarOn)
        overPanelsRow.setTreeEnabled(toolbarOn)
        undoSlideRow.setTreeEnabled(toolbarOn)
        // Sharing the suggestion row, the toolbar always scrolls on its one row.
        overflow.setTreeEnabled(toolbarOn && !KeyboardSettings.TOOLBAR_SHARED_ROW.get(this))
        reorderHint.setTreeEnabled(toolbarOn)
        tools.setTreeEnabled(toolbarOn)
    }
    sharedRow = switchRow(R.string.shared_row, R.string.shared_row_desc, KeyboardSettings.TOOLBAR_SHARED_ROW) { refreshRows() }
    holdRow = switchRow(R.string.toolbar_hold, R.string.toolbar_hold_desc, KeyboardSettings.TOOLBAR_HOLD)

    val body = column {
        addGroup(switchRow(R.string.show_toolbar, R.string.show_toolbar_desc, KeyboardSettings.TOOLBAR_ENABLED) { refreshRows() })
        addGroup(sharedRow)
        addMore {
            addGroup(overflow)
            addGroup(overPanelsRow)
            addGroup(holdRow)
            addGroup(undoSlideRow)
            addGroup(sliderRow(R.string.bar_hold, R.string.bar_hold_desc, KeyboardSettings.BAR_HOLD_MS, "ms", step = 10))
        }

        addHeading(R.string.section_tools)
        addGroup(reorderHint, tools)
    }
    return lockableCard(
        title = R.string.page_toolbar,
        body = body,
        group = SettingsGroup.TOOLBAR,
        withPreview = true,
        refreshRows = ::refreshRows
    )
}

/** The tools of all the apps, and of each one that has its own. */
private fun SettingsActivity.createToolLists(): LinearLayout {
    val content = column()
    val held = ArrayList<() -> Unit>()
    fun show(app: String?) {
        val apps = ToolbarConfig.apps(this)
        content.removeAllViews()
        held.clear()
        evenRows(
            listOf(choiceButton(getString(R.string.toolbar_everywhere), app == null) { show(null) }) +
                apps.map { choiceButton(appName(it), it == app) { show(it) } } +
                choiceButton(getString(R.string.toolbar_add_app), picked = false) {
                    pickApp(R.string.toolbar_add_app, first = apps) {
                        // It starts from what it showed until now.
                        if (it !in ToolbarConfig.apps(this)) ToolbarConfig.save(this, ToolbarConfig.items(this), it)
                        show(it)
                    }
                }
        ).forEach(content::addView)
        content.addView(rowSubtitle(
            if (app == null) getString(R.string.toolbar_everywhere_desc) else getString(R.string.toolbar_app_desc, appName(app)), bottomDp = 10
        ))
        content.addView(createToolList(app, held))
        if (app != null) content.addView(actionButton(getString(R.string.toolbar_forget_app), accent = false) {
            ToolbarConfig.forget(this, app)
            show(null)
        })
    }
    show(null)
    settingRowRefreshers += { held.forEach { refresh -> refresh() } }
    return content
}

/** Every tool, to turn on or off and to drag into place. [held] gets what tells again what holding each one does. */
private fun SettingsActivity.createToolList(app: String?, held: MutableList<() -> Unit>): LinearLayout {
    val items = ToolbarConfig.items(this, app)
    val list = column()
    val reorder = DragReorder(
        list = list,
        page = pages::scroll,
        onLifted = { row, lifted ->
            row.background = toolRowBackground(lifted)
            row.elevation = if (lifted) dp(4).toFloat() else 0f
        },
        onMoved = { from, to ->
            items.add(to, items.removeAt(from))
            ToolbarConfig.save(this, items, app)
        }
    )
    for (item in items) list.addView(createToolRow(item, reorder, held) { ToolbarConfig.save(this, items, app) })
    reorder.describePlaces()
    return list
}

private fun SettingsActivity.toolRowBackground(lifted: Boolean) =
    roundedBox(uiColor(R.color.key_action_bg), 10).apply {
        if (lifted) setStroke(dp(2), uiColor(R.color.key_enter_bg))
    }

private fun SettingsActivity.createToolRow(
    item: ToolbarItem,
    reorder: DragReorder,
    held: MutableList<() -> Unit>,
    onToggled: () -> Unit
) = row {
    val name = getString(item.tool.title)
    background = toolRowBackground(lifted = false)
    setPadding(dp(6), dp(6), dp(10), dp(6))
    layoutParams = fullWidth().apply { bottomMargin = dp(6) }

    val handle = tintedIcon(R.drawable.ic_drag_handle).apply {
        alpha = 0.65f
        contentDescription = getString(R.string.drag_to_reorder, name)
        layoutParams = square(dp(36))
    }
    reorder.attach(handle, this)
    addView(handle)
    addView(createToolBadge(item.tool))
    addView(createToolName(item.tool, held))
    addView(CheckBox(context).apply {
        isChecked = item.enabled
        contentDescription = name
        buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
        setOnCheckedChangeListener { _, isChecked ->
            item.enabled = isChecked
            onToggled()
        }
    })
}

/** The name of [tool] over what holding its button does, to tap for another. */
private fun SettingsActivity.createToolName(tool: ToolbarTool, refreshers: MutableList<() -> Unit>): View {
    val name = getString(tool.title)
    val repeats = (tool.action as? EditorTool)?.repeats == true
    val ownHold = getString(if (repeats) R.string.toolbar_held_repeats else R.string.toolbar_held_name)
    // In the color of what can be tapped: nothing else tells that this is the user's choice.
    val held = textView("", 13f, MEDIUM_FONT, uiColor(R.color.key_enter_bg)) { setPadding(0, dp(3), 0, dp(3)) }
    fun refresh() {
        held.isVisible = KeyboardSettings.TOOLBAR_HOLD.get(this)
        val second = ToolbarConfig.heldTools(this)[tool.id]?.title
        held.text = getString(R.string.toolbar_held, getString(second ?: if (repeats) R.string.toolbar_held_repeats else R.string.toolbar_held_choose))
    }
    refresh()
    refreshers += ::refresh
    return column {
        layoutParams = stretched()
        background = rippleBackground(10)
        addView(textView(name, 14f, Typeface.DEFAULT_BOLD))
        addView(held)
        setOnClickListener {
            if (!KeyboardSettings.TOOLBAR_HOLD.get(context)) return@setOnClickListener
            pickTool(getString(R.string.toolbar_held_pick, name), ownHold, KeyGestures.TOOLS_AT_ONCE - tool, ToolbarConfig.heldTools(context)[tool.id]) {
                ToolbarConfig.hold(context, tool, it)
            }
        }
    }
}

/** What the toolbar shows for [tool]: its short label, or its icon. */
private fun SettingsActivity.createToolBadge(tool: ToolbarTool): View {
    val label = tool.textLabel
    val badge = if (label == null) tintedIcon(tool.iconRes)
    else textView(label, 12f, Typeface.DEFAULT_BOLD) { gravity = Gravity.CENTER }
    return badge.apply {
        // The handle and the checkbox both say the tool's name already.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = square(dp(28)).apply {
            marginStart = dp(4)
            marginEnd = dp(10)
        }
    }
}

private fun SettingsActivity.tintedIcon(icon: Int) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
    scaleType = ImageView.ScaleType.CENTER
}
