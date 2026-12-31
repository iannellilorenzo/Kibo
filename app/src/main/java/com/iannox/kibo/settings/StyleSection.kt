package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.StyleCoat
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.backdrop
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.opaque
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.styledBox
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.uiColor

/** The colors a [UiStyle] is shown with, which may be [picked][isPicked] by the user. */
internal data class SampleColors(val coat: StyleCoat, val accent: Int, val ink: Int, val isPicked: Boolean = false)

/** Those of the keyboard. The app context, like its own: Settings may be forced dark by its AMOLED option. */
internal fun Context.keySampleColors() = KeyboardPalette.plain(applicationContext).run {
    SampleColors(StyleCoat(background, opaque(keyBg), opaque(keyActionBg)), keyEnterBg, keyText, ThemePick.current(applicationContext).mode == ThemeSettings.THEME_OWN)
}

internal fun SettingsActivity.createScreenStyleSection(): View {
    val colors = SampleColors(ScreenTheme.plainCoat(this), uiColor(R.color.key_enter_bg), uiColor(R.color.key_text))
    fun levels(title: Int, setting: IntSetting, few: Int, many: Int) = column {
        addView(rowTitle(getString(title)).apply { setPadding(0, 0, 0, dp(8)) })
        addView(segmentedSelector(title, setting, listOf(
            few to getString(R.string.level_low), setting.default to getString(R.string.level_medium), many to getString(R.string.level_high)
        )))
    }
    val followsKeys = followsKeyStyle
    val follow = toggleRow(R.string.screen_style_as_keys, R.string.screen_style_as_keys_desc, materialSwitch(followsKeys) { follows ->
        // From the one there is, to pick another.
        ScreenSettings.SCREEN_STYLE.set(this, if (follows) ScreenSettings.SCREEN_STYLE_AS_KEYS else KeyboardSettings.KEY_STYLE.get(this))
        recreate()
    })
    return styleSection(
        R.string.screen_style, R.string.screen_style_desc, ScreenSettings.SCREEN_STYLE, { colors }, { BoxLook.ofScreens(this) },
        clear = levels(R.string.style_clear, ScreenSettings.SCREEN_CLEAR_PCT, few = 25, many = BoxLook.MOST_CLEAR_SCREEN),
        depth = levels(R.string.style_depth, ScreenSettings.SCREEN_DEPTH_DP, few = 2, many = 5),
        follow = follow, isFollowing = followsKeys
    ) { recreate() }
}

private val Context.followsKeyStyle get() = ScreenSettings.SCREEN_STYLE.get(this) == ScreenSettings.SCREEN_STYLE_AS_KEYS

internal fun SettingsActivity.createKeyStyleSection(): View = column {
    addView(styleSection(
        R.string.key_style, R.string.key_style_desc, KeyboardSettings.KEY_STYLE, ::keySampleColors, { BoxLook.ofAllKeys(this@createKeyStyleSection) },
        clear = sliderRow(R.string.style_clear, R.string.key_style_clear_desc, KeyboardSettings.KEY_CLEAR_PCT, "%", step = 5),
        depth = sliderRow(R.string.style_depth, R.string.key_style_depth_desc, KeyboardSettings.KEY_DEPTH_DP, "dp")
    ) { if (followsKeyStyle) recreate() })
    addView(noteOfTheme(R.string.key_style_of_theme) { it.look != null })
}

/** Says with [text] that the theme on show [has its own][hasOwn] of what is set for all the others, while it does. */
internal fun SettingsActivity.noteOfTheme(text: Int, hasOwn: (OwnTheme) -> Boolean): View {
    val note = subsectionSubtitle()
    fun refresh() {
        val theme = OwnThemes.active(this, shownThemeSlot)?.takeIf(hasOwn)
        note.isVisible = theme != null
        if (theme != null) note.text = getString(text, theme.name)
    }
    refresh()
    settingRowRefreshers += ::refresh
    // Turning to the other of two themes changes no setting.
    themeDependentRefreshers += ::refresh
    return note
}

/** With how strong the style is under it, for those it counts for: how [clear] the glass, how much [depth] thick boxes have. */
private fun SettingsActivity.styleSection(
    title: Int, about: Int, setting: IntSetting, colors: () -> SampleColors, look: () -> BoxLook, clear: View, depth: View,
    follow: View? = null, isFollowing: Boolean = false, onPick: () -> Unit
): View {
    val content = column { if (follow != null) setPadding(0, dp(8), 0, 0) }
    fun pick(style: Int) {
        setting.set(this, style)
        onPick()
    }
    var drawn: Pair<BoxLook, SampleColors>? = null
    fun show() {
        val current = look()
        val shown = colors()
        // Told of every setting that changes, as each step of a slider.
        if (drawn == current to shown) return
        drawn = current to shown
        content.removeAllViews()
        styleCells(current, shown) { pick(it.ordinal) }.forEach(content::addView)
        pages.setShown(content, !isFollowing)
        pages.setShown(clear, !isFollowing && current.style == UiStyle.GLASS)
        pages.setShown(depth, !isFollowing && current.style.isThick)
    }
    show()
    settingRowRefreshers += ::show
    changeables.add(setting, getString(title), { getString(UiStyle.entries.getOrNull(it)?.title ?: R.string.screen_style_as_keys) }, ::pick)
    for (row in listOf(clear, depth)) row.setPadding(0, dp(12), 0, 0)
    return titledSection(title, about, *listOfNotNull(follow, content, clear, depth).toTypedArray(), topDp = 0)
}

/** Every style as strong as [look], the one it has picked. */
internal fun Context.styleCells(look: BoxLook, colors: SampleColors, heightDp: Int = 104, onPick: (UiStyle) -> Unit): List<View> =
    evenRows(UiStyle.entries.map { styleCell(look.copy(style = it), colors, isPicked = it == look.style) { onPick(it) } }, perRow = 3, heightDp)

private fun Context.styleCell(look: BoxLook, colors: SampleColors, isPicked: Boolean, onClick: () -> Unit) = column {
    gravity = Gravity.CENTER
    setPadding(dp(5), dp(5), dp(5), dp(5))
    isSelected = isPicked
    background = if (isPicked) pickedBox() else rippleBackground(16)
    addView(StyleSample(context, look, colors), LinearLayout.LayoutParams(fullWidth().width, 0, 1f))
    addView(textView(getString(look.style.title), 12f) {
        gravity = Gravity.CENTER
        shrinkToFit()
        setPadding(0, dp(4), 0, 0)
    }, fullWidth())
    setOnClickListener { if (!isPicked) onClick() }
}

/** A few boxes with a [look], as they would be on their page. */
@SuppressLint("ViewConstructor") // Never in a layout.
internal class StyleSample(context: Context, private val look: BoxLook, private val colors: SampleColors) : View(context) {
    private val coat = colors.coat.dressed(look.style, colors.accent, colors.ink, colors.isPicked)
    private val page = look.style.backdrop(coat.page, colors.accent)
    private val radius = context.dp(7).toFloat()
    private val word = box(look.surface(coat.surface))
    private val row = listOf(box(look.surface(coat.surface)), box(look.surface(coat.action)), box(colors.accent))
    private val outline = Path()

    private fun box(fill: Int) = styledBox(look, fill, radius, radius, colors.ink, colors.accent)

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val margin = context.dp(8)
        val gap = context.dp(5)
        val middle = height / 2
        val key = (width - margin * 2 - gap * 2) / 3
        page.setBounds(0, 0, width, height)
        word.setBounds(margin, margin, width - margin, middle - gap / 2)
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
        word.draw(canvas)
        for (box in row) box.draw(canvas)
    }
}
