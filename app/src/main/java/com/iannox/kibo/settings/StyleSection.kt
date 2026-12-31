package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.prefs.BoolSetting
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.prefs.IntValue
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.LookSample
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
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.rowSubtitle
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
internal fun Context.keySampleColors() =
    KeyboardPalette.plain(applicationContext).sampleColors(isPicked = ThemePick.current(applicationContext).mode == ThemeSettings.THEME_OWN)

/** Those of a theme with no photo. */
internal fun OwnTheme.sampleColors() = palette(hasPhoto = false).sampleColors(isPicked = true)

/** What Kibo draws behind its keys, if it is anything. */
internal fun OwnTheme.sampleScene(context: Context): Drawable? {
    val pick = scenePick ?: return null
    val plain = palette(hasPhoto = false)
    return plain.copy(look = look ?: plain.look).over(pick).backdrop(context, null)
}

private fun KeyboardPalette.sampleColors(isPicked: Boolean) =
    SampleColors(StyleCoat(background, opaque(keyBg), opaque(keyActionBg)), keyEnterBg, keyText, isPicked)

internal fun SettingsActivity.createScreenStyleSection(): View = column {
    addView(screenStyles())
    addView(lightsRow(R.string.screen_light_tilts_desc, ScreenSettings.SCREEN_LIGHT_TILTS, onToggle = { followLights() }) {
        BoxLook.ofScreens(this@createScreenStyleSection)
    })
}

/** The page starts over with the light that follows the phone, or without. */
private fun SettingsActivity.followLights() = findViewById<ViewGroup>(android.R.id.content).getChildAt(0).paintPage()

private fun SettingsActivity.screenStyles(): View {
    val colors = SampleColors(ScreenTheme.plainCoat(this), uiColor(R.color.key_enter_bg), uiColor(R.color.key_text))
    fun levels(title: Int, setting: IntSetting, vararg options: Pair<Int, Int>) = column {
        addView(rowTitle(getString(title)).apply { setPadding(0, 0, 0, dp(8)) })
        addView(segmentedSelector(title, setting, options.map { (value, name) -> value to getString(name) }))
    }
    fun strengths(title: Int, setting: IntSetting, few: Int, many: Int) =
        levels(title, setting, few to R.string.level_low, setting.default to R.string.level_medium, many to R.string.level_high)
    val followsKeys = followsKeyStyle
    val follow = toggleRow(R.string.screen_style_as_keys, R.string.screen_style_as_keys_desc, materialSwitch(followsKeys) { follows ->
        // From the one there is, to pick another.
        ScreenSettings.SCREEN_STYLE.set(this, if (follows) ScreenSettings.SCREEN_STYLE_AS_KEYS else KeyboardSettings.KEY_STYLE.get(this))
        recreate()
    })
    return styleSection(
        R.string.screen_style, R.string.screen_style_desc, ScreenSettings.SCREEN_STYLE, { colors }, { BoxLook.ofScreens(this) },
        glass = buildList {
            add(strengths(R.string.style_clear, ScreenSettings.SCREEN_CLEAR_PCT, few = 25, many = BoxLook.MOST_CLEAR_SCREEN))
            add(tintRow(R.string.screen_tint_desc, ScreenSettings.SCREEN_TINT))
            if (!UiStyle.hasLens) return@buildList
            add(levels(
                R.string.style_frost, ScreenSettings.SCREEN_FROST_PCT,
                0 to R.string.level_none, BoxLook.FROST_PCT to R.string.level_low, 60 to R.string.level_medium, 100 to R.string.level_high
            ))
            add(strengths(R.string.style_bend, ScreenSettings.SCREEN_BEND_PCT, few = 40, many = 180))
        },
        depth = strengths(R.string.style_depth, ScreenSettings.SCREEN_DEPTH_DP, few = 2, many = 5),
        backdrop = levels(
            R.string.style_backdrop, ScreenSettings.SCREEN_BACKDROP_PCT,
            0 to R.string.level_none, 50 to R.string.level_low, BoxLook.BACKDROP_PCT to R.string.level_high
        ),
        second = ScreenSettings.SCREEN_SECOND_COLOR, follow = follow, isFollowing = followsKeys
    ) { recreate() }
}

private val Context.followsKeyStyle get() = ScreenSettings.SCREEN_STYLE.get(this) == ScreenSettings.SCREEN_STYLE_AS_KEYS

internal fun SettingsActivity.createKeyStyleSection(): View = column {
    addView(styleSection(
        R.string.key_style, R.string.key_style_desc, KeyboardSettings.KEY_STYLE, ::keySampleColors, { BoxLook.ofAllKeys(this@createKeyStyleSection) },
        glass = glassRows(KeyboardSettings.KEY_CLEAR_PCT, KeyboardSettings.KEY_FROST_PCT, KeyboardSettings.KEY_BEND_PCT) +
            tintRow(R.string.style_tint_desc, KeyboardSettings.KEY_TINT),
        depth = sliderRow(R.string.style_depth, R.string.key_style_depth_desc, KeyboardSettings.KEY_DEPTH_DP, "dp"),
        backdrop = sliderRow(R.string.style_backdrop, R.string.key_style_backdrop_desc, KeyboardSettings.KEY_BACKDROP_PCT, "%", step = 10),
        second = KeyboardSettings.KEY_SECOND_COLOR
    ) { if (followsKeyStyle) recreate() })
    addView(noteOfTheme(R.string.key_style_of_theme) { it.look != null })
    addView(lightsRow(R.string.key_light_tilts_desc, KeyboardSettings.KEY_LIGHT_TILTS) {
        BoxLook.ofKeys(this@createKeyStyleSection, shownThemeSlot.pick(context))
    })
}

/** Whether the light on glass follows the phone, while the [look] is of it. */
private fun SettingsActivity.lightsRow(about: Int, setting: BoolSetting, onToggle: (Boolean) -> Unit = {}, look: () -> BoxLook): View {
    val row = switchRow(R.string.key_light_tilts, about, setting, onToggle)
    fun show() = pages.setShown(row, look().style == UiStyle.GLASS)
    show()
    settingRowRefreshers += ::show
    themeDependentRefreshers += ::show
    return row.apply { setPadding(0, dp(12), 0, dp(6)) }
}

private fun SettingsActivity.tintRow(about: Int, setting: IntSetting) = column {
    addView(rowTitle(getString(R.string.style_tint)))
    addView(rowSubtitle(getString(about), bottomDp = 8))
    addView(settingSwatches(R.string.style_tint, R.string.style_tint, setting, orAsTheme = true))
}

/** For how strong the glass of the keys is. */
internal fun SettingsActivity.glassRows(clear: IntValue, frost: IntValue, bend: IntValue): List<View> = buildList {
    add(sliderRow(R.string.style_clear, R.string.key_style_clear_desc, clear, "%", step = 5))
    if (UiStyle.hasLens) {
        add(sliderRow(R.string.style_frost, R.string.key_style_frost_desc, frost, "%", step = 5))
        add(sliderRow(R.string.style_bend, R.string.key_style_bend_desc, bend, "%", step = 10))
    }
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

/**
 * With how strong the style is under it, for those it counts for: the rows of the [glass], how much [depth] thick boxes have, how much
 * there is to see of the [backdrop], and the [second] color.
 */
private fun SettingsActivity.styleSection(
    title: Int, about: Int, setting: IntSetting, colors: () -> SampleColors, look: () -> BoxLook, glass: List<View>, depth: View,
    backdrop: View, second: IntSetting, follow: View? = null, isFollowing: Boolean = false, onPick: () -> Unit
): View {
    val secondRow = secondColorRow(settingSwatches(R.string.style_second, R.string.style_second, second, orAsTheme = true))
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
        for (row in glass) pages.setShown(row, !isFollowing && current.style == UiStyle.GLASS)
        pages.setShown(depth, !isFollowing && current.style.isThick)
        for (row in listOf(backdrop, secondRow)) pages.setShown(row, !isFollowing && current.style != UiStyle.MATERIAL)
    }
    show()
    settingRowRefreshers += ::show
    changeables.add(setting, getString(title), { getString(UiStyle.entries.getOrNull(it)?.title ?: R.string.screen_style_as_keys) }, ::pick)
    val rows = glass + listOf(depth, backdrop, secondRow)
    for (row in rows) row.setPadding(0, dp(12), 0, 0)
    return titledSection(title, about, *(listOfNotNull(follow, content) + rows).toTypedArray(), topDp = 0)
}

/** For the color that goes with the accent, which one of the [swatches] picks. */
internal fun Context.secondColorRow(swatches: View) = column {
    addView(rowTitle(getString(R.string.style_second)))
    addView(rowSubtitle(getString(R.string.style_second_desc), bottomDp = 8))
    addView(swatches)
}

/** Every style as strong as [look], the one it has picked. */
internal fun Context.styleCells(look: BoxLook, colors: SampleColors, heightDp: Int = 104, onPick: (UiStyle) -> Unit): List<View> =
    evenRows(UiStyle.entries.map { styleCell(look.copy(style = it), colors, isPicked = it == look.style) { onPick(it) } }, perRow = 3, heightDp)

private fun Context.styleCell(look: BoxLook, colors: SampleColors, isPicked: Boolean, onClick: () -> Unit) =
    sampleCell(StyleSample(this, look, colors), getString(look.style.title), isPicked, onClick)

internal fun Context.sampleCell(sample: View, name: String, isPicked: Boolean = false, onClick: () -> Unit) = column {
    gravity = Gravity.CENTER
    setPadding(dp(5), dp(5), dp(5), dp(5))
    isSelected = isPicked
    background = if (isPicked) pickedBox() else rippleBackground(16)
    addView(sample, LinearLayout.LayoutParams(fullWidth().width, 0, 1f))
    addView(textView(name, 12f) {
        gravity = Gravity.CENTER
        shrinkToFit()
        setPadding(0, dp(4), 0, 0)
    }, fullWidth())
    setOnClickListener { if (!isPicked) onClick() }
}

/** A few boxes with a [look], as they would be on their page. */
@SuppressLint("ViewConstructor") // Never in a layout.
internal class StyleSample(
    context: Context, private val look: BoxLook, private val colors: SampleColors, scene: Drawable? = null
) : View(context), LookSample {
    private val coat = colors.coat.dressed(look, colors.accent, colors.ink, colors.isPicked)
    private val radius = context.dp(7).toFloat()
    private val word = box(look.surface(coat.surface))
    private val row = listOf(box(look.surface(coat.surface)), box(look.surface(coat.action)), box(colors.accent))

    init {
        background = scene ?: look.backdrop(coat.page, colors.accent)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
        }
    }

    // As a background of its own would be, for the glass to find what it is over.
    private fun box(fill: Int) = styledBox(look, fill, radius, radius, colors.ink, colors.accent).also { it.callback = this }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val margin = context.dp(8)
        val gap = context.dp(5)
        val middle = height / 2
        val key = (width - margin * 2 - gap * 2) / 3
        word.setBounds(margin, margin, width - margin, middle - gap / 2)
        for ((i, box) in row.withIndex()) {
            val left = margin + (key + gap) * i
            box.setBounds(left, middle + gap - gap / 2, left + key, height - margin)
        }
    }

    override fun onDraw(canvas: Canvas) {
        word.draw(canvas)
        for (box in row) box.draw(canvas)
    }
}
