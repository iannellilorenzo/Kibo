package com.iannox.kibo

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal fun SettingsActivity.createToolbarCustomizationCard(): LinearLayout {
    val items = KiboPrefs.getToolbarConfig(this)
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    val modeSelector = createTwoOptionSelectorRow(
        title = getString(R.string.toolbar_overflow),
        subtitle = getString(R.string.toolbar_overflow_desc),
        leftLabel = getString(R.string.toolbar_scrollable),
        rightLabel = getString(R.string.toolbar_multi_row),
        initialRightSelected = KiboPrefs.TOOLBAR_MULTI_ROW.get(this)
    ) { multiRow ->
        KiboPrefs.TOOLBAR_MULTI_ROW.set(this, multiRow)
    }

    val listContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    val subtitleHint = TextView(this).apply {
        text = getString(R.string.toolbar_reorder_hint)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, 0, 0, dp(10))
    }

    lateinit var sharedRow: View
    fun applySubControlsState(toolbarOn: Boolean) {
        setViewTreeEnabled(sharedRow, toolbarOn)
        // Sharing the suggestion row, the toolbar always scrolls on its one row.
        setViewTreeEnabled(modeSelector, toolbarOn && !KiboPrefs.TOOLBAR_SHARED_ROW.get(this))
        setViewTreeEnabled(subtitleHint, toolbarOn)
        setViewTreeEnabled(listContainer, toolbarOn)
    }

    body.addView(createBoolSettingSwitch(
        title = getString(R.string.show_toolbar),
        subtitle = getString(R.string.show_toolbar_desc),
        setting = KiboPrefs.TOOLBAR_ENABLED
    ) { checked ->
        applySubControlsState(checked)
    })
    sharedRow = createBoolSettingSwitch(
        title = getString(R.string.shared_row),
        subtitle = getString(R.string.shared_row_desc),
        setting = KiboPrefs.TOOLBAR_SHARED_ROW
    ) {
        applySubControlsState(KiboPrefs.TOOLBAR_ENABLED.get(this))
    }
    body.addView(divider())
    body.addView(sharedRow)
    body.addView(divider())
    body.addView(modeSelector)
    body.addView(divider())
    body.addView(subtitleHint)
    body.addView(listContainer)

    val reorder = DragReorder(
        list = listContainer,
        page = ::scrollRoot,
        onLifted = { row, lifted ->
            row.background = toolbarRowBackground(lifted)
            row.elevation = if (lifted) dp(4).toFloat() else 0f
        },
        onMoved = { from, to ->
            items.add(to, items.removeAt(from))
            KiboPrefs.saveToolbarConfig(this, items)
        }
    )
    for (item in items) {
        listContainer.addView(buildDraggableToolbarRow(item, items, reorder))
    }
    reorder.describePlaces()
    return createLockableGroupCard(
        title = R.string.page_toolbar,
        icon = R.drawable.ic_set_toolbar,
        summary = R.string.page_toolbar_summary,
        body = body,
        group = KiboPrefs.SettingsGroup.TOOLBAR,
        withPreview = true
    ) { locked ->
        if (!locked) applySubControlsState(KiboPrefs.TOOLBAR_ENABLED.get(this))
    }
}

private fun SettingsActivity.createTwoOptionSelectorRow(
    title: String,
    subtitle: String,
    leftLabel: String,
    rightLabel: String,
    initialRightSelected: Boolean,
    onSelectionChanged: (Boolean) -> Unit
): LinearLayout {
    var rightSelected = initialRightSelected

    val wrapper = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    wrapper.addView(TextView(this).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
    })

    wrapper.addView(TextView(this).apply {
        text = subtitle
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, dp(10))
    })

    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    val leftBtn = Button(this).apply {
        text = leftLabel
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        minimumWidth = 0
        minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
    }

    val rightBtn = Button(this).apply {
        text = rightLabel
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        minimumWidth = 0
        minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
            marginStart = dp(8)
        }
    }

    fun refresh() {
        leftBtn.setTextColor(uiColor(if (!rightSelected) R.color.key_enter_text else R.color.key_text))
        leftBtn.background = roundedBox(
            uiColor(if (!rightSelected) R.color.key_enter_bg else R.color.key_action_bg),
            10
        )
        rightBtn.setTextColor(uiColor(if (rightSelected) R.color.key_enter_text else R.color.key_text))
        rightBtn.background = roundedBox(
            uiColor(if (rightSelected) R.color.key_enter_bg else R.color.key_action_bg),
            10
        )
    }

    leftBtn.setOnClickListener {
        if (rightSelected) {
            rightSelected = false
            refresh()
            onSelectionChanged(false)
        }
    }

    rightBtn.setOnClickListener {
        if (!rightSelected) {
            rightSelected = true
            refresh()
            onSelectionChanged(true)
        }
    }

    refresh()
    bar.addView(leftBtn)
    bar.addView(rightBtn)
    wrapper.addView(bar)
    return wrapper
}

private fun SettingsActivity.toolbarRowBackground(lifted: Boolean) =
    roundedBox(uiColor(R.color.key_action_bg), 10).apply {
        if (lifted) setStroke(dp(2), uiColor(R.color.key_enter_bg))
    }

private fun SettingsActivity.buildDraggableToolbarRow(
    item: KiboPrefs.ToolbarItemConfig,
    items: List<KiboPrefs.ToolbarItemConfig>,
    reorder: DragReorder
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = toolbarRowBackground(lifted = false)
        setPadding(dp(6), dp(6), dp(10), dp(6))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(6)
        }
    }

    val dragHandle = ImageView(this).apply {
        setImageResource(R.drawable.ic_drag_handle)
        imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
        alpha = 0.65f
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = getString(R.string.drag_to_reorder, getString(item.tool.title))
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
    }

    val badgeParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
        marginStart = dp(4)
        marginEnd = dp(10)
    }

    val badgeView: View = if (item.tool.textLabel != null) {
        TextView(this).apply {
            text = item.tool.textLabel
            gravity = Gravity.CENTER
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            layoutParams = badgeParams
        }
    } else {
        ImageView(this).apply {
            setImageResource(item.tool.iconRes)
            imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = badgeParams
        }
    }

    // The handle and the checkbox both say the tool's name already.
    badgeView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO

    val titleView = TextView(this).apply {
        text = getString(item.tool.title)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    val checkBox = CheckBox(this).apply {
        isChecked = item.enabled
        contentDescription = getString(item.tool.title)
        buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
        setOnCheckedChangeListener { _, isChecked ->
            item.enabled = isChecked
            KiboPrefs.saveToolbarConfig(this@buildDraggableToolbarRow, items)
        }
    }

    reorder.attach(dragHandle, row)

    row.addView(dragHandle)
    row.addView(badgeView)
    row.addView(titleView)
    row.addView(checkBox)
    return row
}
