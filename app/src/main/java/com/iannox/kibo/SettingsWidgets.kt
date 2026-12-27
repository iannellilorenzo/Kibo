package com.iannox.kibo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.SettingsActivity.Companion.DIVIDER_TAG

// What the pages are made of: groups of rows, sections with a title, and the controls inside.

/** Adds [rows] to a page as one group, with a line between it and what is above. */
internal fun LinearLayout.addGroup(vararg rows: View) {
    if (childCount > 0) addView(context.divider())
    rows.forEach(::addView)
}

internal fun Context.divider() = View(this).apply {
    tag = DIVIDER_TAG
    setBackgroundColor(uiColor(R.color.key_text))
    alpha = 0.08f
    layoutParams = fullWidth(dp(1)).apply {
        topMargin = dp(12)
        bottomMargin = dp(12)
    }
}

/** A title and what it is about over [content], for controls that need the whole width. */
internal fun Context.titledSection(
    title: Int,
    subtitle: TextView,
    vararg content: View,
    topDp: Int = 8,
    bottomDp: Int = 0
) = column {
    setPadding(0, dp(topDp), 0, dp(bottomDp))
    addView(subsectionTitle(getString(title)))
    addView(subtitle)
    content.forEach(::addView)
}

internal fun Context.titledSection(title: Int, subtitle: Int, vararg content: View, topDp: Int = 8, bottomDp: Int = 0) =
    titledSection(title, subsectionSubtitle(getString(subtitle)), *content, topDp = topDp, bottomDp = bottomDp)

/** The same for buttons to choose from, under a title as strong as a slider's. */
internal fun Context.titledChoice(title: Int, subtitle: Int, buttons: View) = column {
    addView(rowTitle(getString(title), Typeface.DEFAULT_BOLD))
    addView(rowSubtitle(getString(subtitle), bottomDp = 10))
    addView(buttons)
}

internal fun Context.subsectionTitle(label: String) = textView(label, 15f, MEDIUM_FONT)

internal fun Context.subsectionSubtitle(label: String = "") = textView(label, 12.5f) {
    alpha = 0.7f
    setPadding(0, dp(2), 0, dp(8))
}

internal fun Context.rowTitle(label: String, font: Typeface = MEDIUM_FONT) = textView(label, 16f, font)

internal fun Context.rowSubtitle(label: String, bottomDp: Int = 0) = textView(label, 13f) {
    alpha = 0.7f
    setPadding(0, dp(2), 0, dp(bottomDp))
}

internal fun Context.cardTitle(label: String) =
    textView(label, 24f, Typeface.create("sans-serif", Typeface.NORMAL)) { layoutParams = stretched() }

/** A switch bound to [setting]; [onToggle] runs once the new value is stored. */
internal fun SettingsActivity.switchRow(
    title: Int,
    subtitle: String,
    setting: KiboPrefs.BoolSetting,
    onToggle: (Boolean) -> Unit = {}
): LinearLayout {
    val toggle = materialSwitch(setting.get(this)) { checked ->
        if (checked != setting.get(this)) setting.set(this, checked)
        onToggle(checked)
    }
    settingRowRefreshers += { toggle.isChecked = setting.get(this) }
    return row {
        background = rippleBackground(14)
        setPadding(0, dp(6), 0, dp(6))
        addView(column {
            layoutParams = stretched().apply { marginEnd = dp(12) }
            addView(rowTitle(getString(title)))
            addView(rowSubtitle(subtitle))
        })
        addView(toggle)
        setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
    }
}

internal fun SettingsActivity.switchRow(
    title: Int,
    subtitle: Int,
    setting: KiboPrefs.BoolSetting,
    onToggle: (Boolean) -> Unit = {}
) = switchRow(title, getString(subtitle), setting, onToggle)

internal fun Context.materialSwitch(checked: Boolean, onToggle: (Boolean) -> Unit): MaterialSwitch {
    val onSurface = uiColor(R.color.key_text)
    return MaterialSwitch(
        this,
        accent = uiColor(R.color.key_enter_bg),
        onAccent = uiColor(R.color.key_enter_text),
        outline = withAlpha(onSurface, 0x99),
        offTrack = withAlpha(onSurface, 0x14)
    ).apply {
        isChecked = checked
        setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
    }
}

/** A row that opens a dialog; [subtitle] is read again whenever a setting changes. */
internal fun SettingsActivity.tapRow(title: Int, subtitle: () -> String, onClick: () -> Unit): LinearLayout {
    val summary = rowSubtitle(subtitle())
    settingRowRefreshers += { summary.text = subtitle() }
    return column {
        background = rippleBackground(14)
        setPadding(0, dp(6), 0, dp(6))
        addView(rowTitle(getString(title)))
        addView(summary)
        setOnClickListener { onClick() }
    }
}

/** A row of a list drawn as one rounded group: round outer corners, nearly square inner ones. */
internal fun Context.groupedRow(position: Int, count: Int) = row {
    background = roundedBox(
        uiColor(R.color.kb_background),
        if (position == 0) 18 else 4,
        if (position == count - 1) 18 else 4
    )
    setPadding(dp(16), dp(6), dp(4), dp(6))
    minimumHeight = dp(56)
    layoutParams = fullWidth().apply { bottomMargin = dp(2) }
}

/** Buttons in rows of [perRow], a last one alone no wider than the others. */
internal fun Context.evenRows(buttons: List<View>, perRow: Int = 3, heightDp: Int = 44): List<View> = buttons.chunked(perRow).map { some ->
    row {
        setPadding(0, 0, 0, dp(6))
        for ((i, button) in (some + List(perRow - some.size) { View(context) }).withIndex()) {
            addView(button, stretched(dp(heightDp)).apply { if (i > 0) marginStart = dp(6) })
        }
    }
}

internal fun Context.emptyListLabel(label: String) = textView(label, 13f) {
    alpha = 0.6f
    setPadding(0, dp(4), 0, dp(8))
}

internal fun Context.iconButton(icon: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
    scaleType = ImageView.ScaleType.CENTER
    background = rippleBackground(22)
    contentDescription = label
    layoutParams = square(dp(44))
    setOnClickListener { onClick() }
}

internal fun Context.accentPill(label: String, onClick: () -> Unit) =
    pillButton(label, uiColor(R.color.key_enter_bg), uiColor(R.color.key_enter_text), onClick)

internal fun Context.plainPill(label: String, onClick: () -> Unit) =
    pillButton(label, uiColor(R.color.key_action_bg), uiColor(R.color.key_text), onClick)

private fun Context.pillButton(label: String, fill: Int, ink: Int, onClick: () -> Unit) =
    textButton(label, 14f, onClick = onClick).apply {
        setTextColor(ink)
        background = rippleBackground(18, fill)
        stateListAnimator = null
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = wrapped()
    }

/** A one-line button for the end of a row, which may be narrower than Android's smallest. */
internal fun Context.smallButton(label: String, onClick: () -> Unit) = textButton(label, 13f, MEDIUM_FONT, onClick).apply {
    isSingleLine = true
    setTextColor(uiColor(R.color.key_text))
    background = rippleBackground(16, uiColor(R.color.key_action_bg))
    stateListAnimator = null
    minWidth = 0
    minHeight = 0
    setPadding(dp(12), dp(6), dp(12), dp(6))
    layoutParams = wrapped()
}

/** A button as wide as the page; the ones that are not its main action go without the accent. */
internal fun Context.actionButton(label: String, accent: Boolean = true, onClick: () -> Unit) =
    textButton(label, 15f, onClick = onClick).apply {
        setTextColor(uiColor(if (accent) R.color.key_enter_text else R.color.key_text))
        background = rippleBackground(24, uiColor(if (accent) R.color.key_enter_bg else R.color.key_action_bg))
        stateListAnimator = null
        // Grows for a label that needs a second line, in a longer language or a larger font.
        minimumHeight = dp(48)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        layoutParams = fullWidth().apply { bottomMargin = dp(10) }
    }

internal fun Context.searchField(hint: Int, hintAlpha: Int, onQuery: (String) -> Unit) = EditText(this).apply {
    val ink = uiColor(R.color.key_text)
    this.hint = getString(hint)
    val lens = getDrawable(R.drawable.ic_set_search)?.mutate()?.apply { setTint(withAlpha(ink, 0xB3)) }
    setCompoundDrawablesRelativeWithIntrinsicBounds(lens, null, null, null)
    compoundDrawablePadding = dp(12)
    setTextColor(ink)
    setHintTextColor(withAlpha(ink, hintAlpha))
    textSize = 15f
    isSingleLine = true
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    background = roundedBox(uiColor(R.color.key_bg), 28)
    setPadding(dp(18), dp(14), dp(18), dp(14))
    onTextChanged(onQuery)
}

/** Enables or disables a view and all it holds, dimming each group that is off. */
internal fun View.setTreeEnabled(enabled: Boolean) {
    isEnabled = enabled
    if (this is ViewGroup) {
        alpha = if (enabled) 1f else 0.45f
        for (i in 0 until childCount) getChildAt(i).setTreeEnabled(enabled)
    }
}
