package com.iannox.kibo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.SettingsActivity.Companion.DIVIDER_TAG

internal fun SettingsActivity.verticalBody() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun Context.iconButton(icon: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
    scaleType = ImageView.ScaleType.CENTER
    background = rippleBackground(22)
    contentDescription = label
    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
    setOnClickListener { onClick() }
}

internal fun Context.pillButton(label: String, bg: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
    text = label
    isAllCaps = false
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    typeface = Typeface.DEFAULT_BOLD
    setTextColor(fg)
    background = rippleBackground(18, bg)
    stateListAnimator = null
    minimumWidth = 0
    minimumHeight = 0
    setPadding(dp(14), dp(8), dp(14), dp(8))
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )
    setOnClickListener { onClick() }
}

/** A row of a list drawn as one rounded group: round outer corners, nearly square inner ones. */
internal fun SettingsActivity.groupedRow(position: Int, count: Int) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    background = roundedBox(
        uiColor(R.color.kb_background),
        if (position == 0) 18 else 4,
        if (position == count - 1) 18 else 4
    )
    setPadding(dp(16), dp(6), dp(4), dp(6))
    minimumHeight = dp(56)
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(2) }
}

internal fun SettingsActivity.emptyListLabel(label: String) = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    setTextColor(uiColor(R.color.key_text))
    alpha = 0.6f
    setPadding(0, dp(4), 0, dp(8))
}

internal fun SettingsActivity.cardTitle(label: String) = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    setTextColor(uiColor(R.color.key_text))
    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
}

internal fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

internal fun Context.rippleBackground(
    radiusDp: Int,
    fill: Int = Color.TRANSPARENT,
    bottomRadiusDp: Int = radiusDp
): RippleDrawable = RippleDrawable(
    ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x1F)),
    roundedBox(fill, radiusDp, bottomRadiusDp),
    roundedBox(Color.WHITE, radiusDp, bottomRadiusDp)
)

internal fun SettingsActivity.setViewTreeEnabled(view: View, enabled: Boolean) {
    view.isEnabled = enabled
    if (view is ViewGroup) {
        view.alpha = if (enabled) 1f else 0.45f
        for (i in 0 until view.childCount) {
            setViewTreeEnabled(view.getChildAt(i), enabled)
        }
    }
}

internal fun View.findSwitch(): CompoundButton? = when (this) {
    is CompoundButton -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findSwitch() }
    else -> null
}

internal fun SettingsActivity.subsectionTitle(label: String): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    typeface = mediumFont
    setTextColor(uiColor(R.color.key_text))
}

internal fun SettingsActivity.subsectionSubtitle(label: String): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
    setTextColor(uiColor(R.color.key_text))
    alpha = 0.7f
    setPadding(0, dp(2), 0, dp(8))
}

internal fun SettingsActivity.divider(): View = View(this).apply {
    tag = DIVIDER_TAG
    setBackgroundColor(uiColor(R.color.key_text))
    alpha = 0.08f
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(1)
    ).apply {
        topMargin = dp(12)
        bottomMargin = dp(12)
    }
}

internal fun SettingsActivity.createActionButton(label: String, onClick: () -> Unit): Button =
    Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_enter_text))
        background = rippleBackground(24, uiColor(R.color.key_enter_bg))
        stateListAnimator = null
        // Grows for a label that needs a second line, in a longer language or a larger font.
        minimumHeight = dp(48)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(10)
        }
        setOnClickListener { onClick() }
    }

private fun SettingsActivity.createSwitchRow(
    title: String,
    subtitle: String,
    current: () -> Boolean,
    onToggle: (Boolean) -> Unit
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    val labels = verticalBody().apply {
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(12)
        }
    }

    labels.addView(TextView(this).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = mediumFont
        setTextColor(uiColor(R.color.key_text))
    })

    labels.addView(TextView(this).apply {
        text = subtitle
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, 0)
    })

    val toggle = materialSwitch(current(), onToggle)
    settingRowRefreshers.add { toggle.isChecked = current() }

    row.addView(labels)
    row.addView(toggle)
    row.background = rippleBackground(14)
    row.setPadding(0, dp(6), 0, dp(6))
    row.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
    return row
}

internal fun SettingsActivity.materialSwitch(checked: Boolean, onToggle: (Boolean) -> Unit): MaterialSwitch {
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

/** A switch bound to [setting]; [onToggle] runs once the new value is stored. */
internal fun SettingsActivity.createBoolSettingSwitch(
    title: String,
    subtitle: String,
    setting: KiboPrefs.BoolSetting,
    onToggle: (Boolean) -> Unit = {}
) = createSwitchRow(title, subtitle, { setting.get(this) }) { checked ->
    if (checked != setting.get(this)) setting.set(this, checked)
    onToggle(checked)
}

internal fun Context.roundedBox(color: Int, radiusDp: Int, bottomRadiusDp: Int = radiusDp): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        val top = dp(radiusDp).toFloat()
        val bottom = dp(bottomRadiusDp).toFloat()
        cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        setColor(color)
    }
