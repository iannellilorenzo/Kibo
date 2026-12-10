package com.iannox.kibo

import com.iannox.kibo.SettingsActivity.Companion.PAGE_TOOLBAR
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal fun SettingsActivity.createToolbarCustomizationCard(): LinearLayout {
    var locked = KiboPrefs.isGroupLocked(this, KiboPrefs.SettingsGroup.TOOLBAR)
    var items = KiboPrefs.getToolbarConfig(this)

    val card = createCardContainer()
    val header = createCardHeader()
    header.addView(cardTitle(PAGE_TOOLBAR))

    lateinit var menu: SettingsActivity.CardMenu
    card.addView(header)

    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    val modeSelector = createTwoOptionSelectorRow(
        title = "Toolbar overflow behavior",
        subtitle = "Swipe horizontally on 1 row or wrap tools evenly onto multiple rows",
        leftLabel = "Scrollable (1 row)",
        rightLabel = "Multi-row wrap",
        initialRightSelected = KiboPrefs.TOOLBAR_MULTI_ROW.get(this)
    ) { multiRow ->
        KiboPrefs.TOOLBAR_MULTI_ROW.set(this, multiRow)
    }

    val listContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    val subtitleHint = TextView(this).apply {
        text = "Drag ⋮⋮ on the left to reorder • Check items to show in toolbar"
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

    fun rebuildRows() {
        listContainer.removeAllViews()
        for (item in items) {
            listContainer.addView(buildDraggableToolbarRow(item, items, listContainer))
        }
        applySubControlsState(!locked && KiboPrefs.TOOLBAR_ENABLED.get(this))
    }

    body.addView(createSwitchRow(
        title = "Show command toolbar",
        subtitle = "Pin customizable action bar above keyboard",
        initialValue = KiboPrefs.TOOLBAR_ENABLED.get(this)
    ) { checked ->
        KiboPrefs.TOOLBAR_ENABLED.set(this, checked)
        applySubControlsState(checked)
    })
    sharedRow = createSwitchRow(
        title = "Share the suggestion row",
        subtitle = "Tools show while there are no words to suggest, so the keyboard is one row shorter",
        initialValue = KiboPrefs.TOOLBAR_SHARED_ROW.get(this)
    ) { checked ->
        KiboPrefs.TOOLBAR_SHARED_ROW.set(this, checked)
        applySubControlsState(KiboPrefs.TOOLBAR_ENABLED.get(this))
    }
    body.addView(divider())
    body.addView(sharedRow)
    body.addView(divider())
    body.addView(modeSelector)
    body.addView(divider())
    body.addView(subtitleHint)
    body.addView(listContainer)

    fun renderLockState() {
        setViewTreeEnabled(body, !locked)
        if (!locked) {
            applySubControlsState(KiboPrefs.TOOLBAR_ENABLED.get(this))
        }
        menu.renderLock(locked)
    }

    menu = CardMenu(
        title = PAGE_TOOLBAR,
        previewHost = body,
        isLocked = { locked },
        onToggleLock = {
            locked = !locked
            KiboPrefs.setGroupLocked(this, KiboPrefs.SettingsGroup.TOOLBAR, locked)
            renderLockState()
        },
        onReset = {
            items = KiboPrefs.resetToolbarConfig(this)
            rebuildRows()
        }
    )
    header.addView(menu.view)

    rebuildRows()
    renderLockState()
    card.addView(body)
    addSection(PAGE_TOOLBAR, R.drawable.ic_set_toolbar, "Which tools show, in what order", card, body)
    return card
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

private fun SettingsActivity.buildDraggableToolbarRow(
    item: KiboPrefs.ToolbarItemConfig,
    items: MutableList<KiboPrefs.ToolbarItemConfig>,
    listContainer: LinearLayout
): LinearLayout {
    val normalBg = roundedBox(uiColor(R.color.key_action_bg), 10)
    val draggingBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(10).toFloat()
        setColor(uiColor(R.color.key_action_bg))
        setStroke(dp(2), uiColor(R.color.key_enter_bg))
    }

    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = normalBg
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
        contentDescription = "Drag to reorder ${item.tool.title}"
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

    val titleView = TextView(this).apply {
        text = item.tool.title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    val checkBox = CheckBox(this).apply {
        isChecked = item.enabled
        buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
        setOnCheckedChangeListener { _, isChecked ->
            item.enabled = isChecked
            KiboPrefs.saveToolbarConfig(this@buildDraggableToolbarRow, items)
        }
    }

    dragHandle.setOnTouchListener { v, event ->
        if (!v.isEnabled) return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                row.background = draggingBg
                row.elevation = dp(4).toFloat()
                row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            MotionEvent.ACTION_MOVE -> {
                val currentIndex = listContainer.indexOfChild(row)
                if (currentIndex == -1) return@setOnTouchListener true
                val pointerYInRow = event.y + v.top
                val rowCenterY = row.top + pointerYInRow

                if (rowCenterY < row.top && currentIndex > 0) {
                    val prevView = listContainer.getChildAt(currentIndex - 1)
                    if (rowCenterY < prevView.top + prevView.height / 2f) {
                        val moved = items.removeAt(currentIndex)
                        items.add(currentIndex - 1, moved)
                        listContainer.removeViewAt(currentIndex)
                        listContainer.addView(row, currentIndex - 1)
                        row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else if (rowCenterY > row.bottom && currentIndex < listContainer.childCount - 1) {
                    val nextView = listContainer.getChildAt(currentIndex + 1)
                    if (rowCenterY > nextView.top + nextView.height / 2f) {
                        val moved = items.removeAt(currentIndex)
                        items.add(currentIndex + 1, moved)
                        listContainer.removeViewAt(currentIndex)
                        listContainer.addView(row, currentIndex + 1)
                        row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                row.background = normalBg
                row.elevation = 0f
                KiboPrefs.saveToolbarConfig(this@buildDraggableToolbarRow, items)
            }
        }
        true
    }

    row.addView(dragHandle)
    row.addView(badgeView)
    row.addView(titleView)
    row.addView(checkBox)
    return row
}
