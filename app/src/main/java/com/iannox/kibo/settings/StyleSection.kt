package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.ui.GlowBackdrop
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.styledBox
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

/** The colors a [UiStyle] is shown with. */
private data class SampleColors(val page: Int, val surface: Int, val accent: Int, val ink: Int)

internal fun SettingsActivity.createScreenStyleSection(): View {
    val colors = SampleColors(uiColor(R.color.kb_background), uiColor(R.color.key_bg), uiColor(R.color.key_enter_bg), uiColor(R.color.key_text))
    // Every box on screen was made in the old one.
    return styleSection(R.string.screen_style, R.string.screen_style_desc, ScreenSettings.SCREEN_STYLE, { colors }) { recreate() }
}

internal fun SettingsActivity.createKeyStyleSection() =
    styleSection(R.string.key_style, R.string.key_style_desc, KeyboardSettings.KEY_STYLE, {
        // The app context, like the keyboard's: Settings may be forced dark by its AMOLED option.
        KeyboardPalette.resolve(applicationContext).run { SampleColors(background, keyBg, keyEnterBg, keyText) }
    })

private fun SettingsActivity.styleSection(
    title: Int, about: Int, setting: IntSetting, colors: () -> SampleColors, onPick: () -> Unit = {}
): View {
    val content = column()
    fun pick(style: Int) {
        setting.set(this, style)
        onPick()
    }
    var drawn: Pair<Int, SampleColors>? = null
    fun show() {
        val current = setting.get(this)
        val shown = colors()
        // Told of every setting that changes, as each step of a slider.
        if (drawn == current to shown) return
        drawn = current to shown
        content.removeAllViews()
        val cells = UiStyle.entries.map { styleCell(it, shown, isPicked = it.ordinal == current) { pick(it.ordinal) } }
        evenRows(cells, perRow = 3, heightDp = 104).forEach(content::addView)
    }
    show()
    settingRowRefreshers += ::show
    changeables.add(setting, getString(title), { getString(UiStyle.entries[it].title) }, ::pick)
    return titledSection(title, about, content, topDp = 0)
}

private fun SettingsActivity.styleCell(style: UiStyle, colors: SampleColors, isPicked: Boolean, onClick: () -> Unit) = column {
    gravity = Gravity.CENTER
    setPadding(dp(5), dp(5), dp(5), dp(5))
    isSelected = isPicked
    background = if (isPicked) pickedBox() else rippleBackground(16)
    addView(StyleSample(context, style, colors), LinearLayout.LayoutParams(fullWidth().width, 0, 1f))
    addView(textView(getString(style.title), 12f) {
        gravity = Gravity.CENTER
        shrinkToFit()
        setPadding(0, dp(4), 0, 0)
    }, fullWidth())
    setOnClickListener { if (!isPicked) onClick() }
}

/** A few boxes of a [style], as they would be on their page. */
@SuppressLint("ViewConstructor") // Never in a layout.
private class StyleSample(context: Context, style: UiStyle, colors: SampleColors) : View(context) {
    private val page: Drawable = if (style == UiStyle.GLASS) GlowBackdrop(colors.page, colors.accent) else ColorDrawable(colors.page)
    private val radius = context.dp(7).toFloat()
    private val surfaces = List(3) { styledBox(style, style.surface(colors.surface, colors.page), radius, radius, colors.ink) }
    private val accent = styledBox(style, colors.accent, radius, radius, colors.ink)
    private val outline = Path()

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val margin = context.dp(8)
        val gap = context.dp(5)
        val middle = height / 2
        val key = (width - margin * 2 - gap * 2) / 3
        page.setBounds(0, 0, width, height)
        surfaces[0].setBounds(margin, margin, width - margin, middle - gap / 2)
        val row = listOf(surfaces[1], surfaces[2], accent)
        for ((i, box) in row.withIndex()) {
            val left = margin + (key + gap) * i
            box.setBounds(left, middle + gap - gap / 2, left + key, height - margin)
        }
        outline.rewind()
        outline.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), context.dp(12).toFloat(), context.dp(12).toFloat(), Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.clipPath(outline)
        page.draw(canvas)
        for (box in surfaces) box.draw(canvas)
        accent.draw(canvas)
    }
}
