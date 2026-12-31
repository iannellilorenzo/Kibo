package com.iannox.kibo.themes

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelBar
import com.iannox.kibo.settings.StyleSample
import com.iannox.kibo.settings.builtInThemes
import com.iannox.kibo.settings.keySampleColors
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha

/** The themes and the styles in place of the keys, which turn to each as it is tapped: [onChanged] has them do it. */
internal class ThemesPanel(private val host: PanelHost, private val onChanged: () -> Unit) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)
    private var list: ScrollView? = null

    /** Kept as the panel is made anew in the colors picked, or what was tapped could jump out of view. */
    private var scrolledTo = 0

    fun build(totalHeightPx: Int): View {
        val worn = ThemePick.current(context)
        val themes = context.builtInThemes().map { (mode, name) -> ThemePick(mode) to name } +
            OwnThemes.all(context).map { ThemePick(ThemeSettings.THEME_OWN, it.id) to it.name }
        val style = BoxLook.ofKeys(context)
        val colors = context.keySampleColors()
        val perRow = (host.panelWidth / dp(CELL_WIDTH_DP)).coerceIn(3, 8)
        val content = context.column {
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(heading(R.string.color_theme))
            context.evenRows(themes.map { (theme, name) -> themeCell(theme, name, theme.isSameAs(worn)) }, perRow).forEach(::addView)
            addView(heading(R.string.key_style))
            val styles = UiStyle.entries.map { styleCell(StyleSample(context, style.copy(style = it), colors), it, it == style.style) }
            context.evenRows(styles, perRow, heightDp = 76).forEach(::addView)
        }
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(content)
                post { scrollY = scrolledTo }
                list = this
            }, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(settingsButton()), fullWidth(dp(44)))
        }
    }

    fun detach() {
        list?.let { if (it.isLaidOut) scrolledTo = it.scrollY }
        list = null
    }

    fun scrollToStart() {
        scrolledTo = 0
    }

    private fun heading(title: Int) = context.textView(context.getString(title), 12f, host.labelFont, palette.barText) {
        isAccessibilityHeading = true
        setPadding(dp(4), dp(4), dp(4), dp(6))
    }

    /** Named in its own colors. */
    private fun themeCell(theme: ThemePick, name: String, isWorn: Boolean): View {
        val colors = KeyboardPalette.plain(context, theme)
        return context.textView(name, 13f, Typeface.DEFAULT_BOLD, colors.barText) {
            gravity = Gravity.CENTER
            shrinkToFit()
            setPadding(dp(6), 0, dp(6), 0)
            background = outlined(colors.background, colors.keyEnterBg, isWorn)
            pickedBy(isWorn) { ThemePick.wear(context, theme) }
        }
    }

    private fun styleCell(sample: View, style: UiStyle, isWorn: Boolean) = context.column {
        setPadding(dp(4), dp(4), dp(4), dp(2))
        background = outlined(Color.TRANSPARENT, palette.keyEnterBg, isWorn)
        addView(sample, LayoutParams(MATCH, 0, 1f))
        addView(context.textView(context.getString(style.title), 11f, host.keyFont, palette.barText) {
            gravity = Gravity.CENTER
            shrinkToFit(maxSp = 11)
        }, fullWidth())
        pickedBy(isWorn) { BoxLook.wear(context, style) }
    }

    private fun outlined(fill: Int, accent: Int, isWorn: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(fill)
        if (isWorn) setStroke(dp(3), accent) else if (fill != Color.TRANSPARENT) setStroke(dp(1), withAlpha(palette.barText, 0x40))
    }

    private fun View.pickedBy(isWorn: Boolean, wear: () -> Unit) {
        isSelected = isWorn
        onTap(host) {
            if (isWorn) return@onTap
            wear()
            onChanged()
        }
    }

    private fun settingsButton(): TextView = context.textView(context.getString(R.string.page_appearance), 13f, host.labelFont, palette.barText) {
        shrinkToFit()
        gravity = Gravity.CENTER
        onTap(host) { SettingsActivity.open(context, R.string.page_appearance) }
    }

    private companion object {
        const val CELL_WIDTH_DP = 90
    }
}
