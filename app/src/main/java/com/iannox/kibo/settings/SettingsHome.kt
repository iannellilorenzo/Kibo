package com.iannox.kibo.settings

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.backdrop
import com.iannox.kibo.ui.blend
import com.iannox.kibo.ui.cardTitle
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.searchField
import com.iannox.kibo.ui.sectionHeading
import com.iannox.kibo.ui.setBadge
import com.iannox.kibo.ui.setListBadge
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.subsectionSubtitle
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped

/** Returns the sign with the version, which tells too whether Kibo is in use. */
internal fun SettingsActivity.addTitle(container: LinearLayout): TextView {
    val accent = uiColor(R.color.key_enter_bg)
    val sign = textView("", 12f, Typeface.DEFAULT_BOLD, accent) {
        background = roundedBox(withAlpha(accent, 0x26), 12)
        setPadding(dp(12), dp(5), dp(12), dp(5))
    }
    container.addView(row {
        setPadding(dp(4), dp(12), dp(4), 0)
        addView(titleIcon, square(dp(44)).apply { marginEnd = dp(12) })
        addView(textView("Kibo", 36f, Typeface.create("sans-serif", Typeface.NORMAL)) { layoutParams = stretched() })
        addView(sign)
    })
    container.addView(textView(getString(R.string.tagline), 14f) {
        alpha = 0.7f
        setPadding(dp(4), dp(2), dp(4), dp(16))
    })
    showOwnIcon()
    return sign
}

private fun SettingsActivity.resolveVersionName(): String =
    orNull {
        packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
    }.orEmpty()

/** The steps that make Kibo the keyboard in use, until the [sign] can say that it is. */
internal fun SettingsActivity.refreshSetup(card: LinearLayout, sign: TextView) {
    val state = KeyboardState.of(this)
    val inUse = state.isOn && state.isInUse
    val version = "v${resolveVersionName()}"
    sign.text = if (inUse) getString(R.string.kibo_active, version) else version
    // It belongs to the home page, which gets it back once the page over it is closed.
    card.isVisible = !inUse && pages.openTitle == 0
    card.removeAllViews()
    if (inUse) return
    card.background = roundedBox(uiColor(R.color.key_bg), 24)
    card.setPadding(dp(18), dp(16), dp(18), dp(10))
    card.addView(cardTitle(getString(R.string.get_started)), wrapped().apply { bottomMargin = dp(4) })
    card.addSetupSteps(state)
}

/** Whether Kibo is among the keyboards [turned on][isOn], and the one [in use][isInUse]. */
internal class KeyboardState private constructor(val isOn: Boolean, val isInUse: Boolean) {
    companion object {
        fun of(context: Context) = KeyboardState(
            isOn = context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == context.packageName },
            isInUse = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${context.packageName}/") == true
        )
    }
}

internal fun LinearLayout.addSetupSteps(state: KeyboardState) {
    addView(context.createSetupStep(1, R.string.enable_kibo, R.string.enable_kibo_desc, state.isOn) {
        context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    })
    addView(context.createSetupStep(2, R.string.switch_to_kibo, R.string.switch_to_kibo_desc, state.isInUse) {
        context.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    })
}

private fun Context.createSetupStep(number: Int, title: Int, subtitle: Int, done: Boolean, onClick: () -> Unit) = row {
    val accent = uiColor(R.color.key_enter_bg)
    setPadding(dp(8), dp(10), dp(8), dp(10))
    addView(textView(
        if (done) "\u2713" else "$number", 14f, Typeface.DEFAULT_BOLD,
        color = if (done) accent else uiColor(R.color.key_enter_text)
    ) {
        gravity = Gravity.CENTER
        setBadge(if (done) withAlpha(accent, 0x26) else accent)
        layoutParams = square(dp(30)).apply { marginEnd = dp(14) }
    })
    addView(column {
        layoutParams = stretched()
        addView(rowTitle(getString(title)))
        addView(subsectionSubtitle(getString(if (done) R.string.done else subtitle)).apply { setPadding(0, dp(2), 0, 0) })
    })
    if (done) {
        alpha = 0.75f
    } else {
        addView(textView("\u203A", 22f, color = accent))
        background = rippleBackground(16)
        setOnClickListener { onClick() }
    }
}

internal fun SettingsActivity.createSettingsSearchBar(onQuery: (String) -> Unit) =
    searchField(R.string.search_settings, hintAlpha = 0x80, onQuery).apply {
        layoutParams = fullWidth().apply { bottomMargin = dp(16) }
    }

/** The home page's list of pages, a rounded group under each title, as in Android's own settings. */
internal fun SettingsActivity.createCategoryList(
    groups: Map<Int, List<SettingsSection>>,
    onOpen: (SettingsSection) -> Unit
) = column {
    layoutParams = fullWidth().apply { bottomMargin = dp(16) }
    var number = 0
    for ((title, sections) in groups) {
        addView(sectionHeading(getString(title), isFirst = childCount == 0).apply { setPadding(dp(18), 0, dp(18), 0) })
        for ((i, section) in sections.withIndex()) {
            addView(createCategoryRow(section, number++).apply {
                background = rippleBackground(
                    if (i == 0) 26 else 6,
                    uiColor(R.color.key_bg),
                    if (i == sections.lastIndex) 26 else 6
                )
                layoutParams = fullWidth().apply { if (i > 0) topMargin = dp(2) }
                setOnClickListener { onOpen(section) }
            })
        }
    }
}

/** The pages opened last, one tap away, on a line that scrolls. */
internal fun SettingsActivity.createRecentPages(recent: List<SettingsSection>, onOpen: (SettingsSection) -> Unit) = HorizontalScrollView(this).apply {
    isHorizontalScrollBarEnabled = false
    layoutParams = fullWidth().apply { bottomMargin = dp(16) }
    addView(row {
        for (section in recent) addView(row {
            setPadding(dp(12), 0, dp(16), 0)
            background = rippleBackground(22, uiColor(R.color.key_bg))
            contentDescription = getString(R.string.recent_page, getString(section.title))
            addView(ImageView(context).apply {
                setImageResource(section.icon)
                imageTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
            }, square(dp(20)).apply { marginEnd = dp(8) })
            addView(textView(getString(section.title), 14f, MEDIUM_FONT))
            setOnClickListener { onOpen(section) }
        }, wrapped(dp(44)).apply { marginEnd = dp(8) })
    })
}

private fun SettingsActivity.createCategoryRow(section: SettingsSection, number: Int) = row {
    val title = getString(section.title)
    val summary = getString(section.summary)
    val accent = uiColor(R.color.key_enter_bg)
    val ink = uiColor(R.color.key_text)
    contentDescription = getString(R.string.page_content_description, title, summary)
    minimumHeight = dp(64)
    setPadding(dp(16), dp(8), dp(12), dp(8))
    addView(ImageView(context).apply {
        setImageResource(section.icon)
        imageTintList = ColorStateList.valueOf(accent)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        setListBadge(number)
        layoutParams = square(dp(40)).apply { marginEnd = dp(16) }
    })
    addView(column {
        layoutParams = stretched()
        addView(textView(title, 16.5f, MEDIUM_FONT))
        addView(textView(summary, 13.5f, color = withAlpha(ink, 0xB3)) { setPadding(0, dp(2), 0, 0) })
    })
    addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_set_chevron)
        imageTintList = ColorStateList.valueOf(withAlpha(ink, 0x80))
    })
}

/**
 * A button over the page's corner, and what it opens under the page: a field to try the keyboard in, with a button that
 * empties it, or puts all of it away once it is empty.
 */
internal fun SettingsActivity.createTestField(): Pair<View, View> {
    val ink = uiColor(R.color.key_text)
    val style = BoxLook.ofScreens(this).style
    val isFlat = style == UiStyle.MATERIAL
    val page = uiColor(if (isFlat) R.color.key_bg else R.color.kb_background)
    val input = EditText(this).apply {
        hint = getString(R.string.test_kibo_here)
        setTextColor(ink)
        setHintTextColor(withAlpha(ink, 0x99))
        textSize = 15f
        maxLines = 5
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = roundedBox(uiColor(if (isFlat) R.color.kb_background else R.color.key_bg), 24, isSunken = true)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        layoutParams = stretched().apply { marginEnd = dp(10) }
    }
    val clear = ImageView(this).apply {
        setImageResource(R.drawable.ic_set_close)
        imageTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_text))
        scaleType = ImageView.ScaleType.CENTER
        background = rippleBackground(24, uiColor(R.color.key_enter_bg))
        contentDescription = getString(R.string.clear)
        layoutParams = square(dp(48))
    }
    val bar = row {
        isVisible = false
        // A 1dp line above the bar: the surface below shows through the layer's top inset.
        background = LayerDrawable(arrayOf(ColorDrawable(blend(page, ink, 0.12f)), style.backdrop(page, uiColor(R.color.key_enter_bg)))).apply {
            setLayerInset(1, 0, dp(1), 0, 0)
        }
        elevation = dp(6).toFloat()
        setPadding(dp(16), dp(10), dp(16), dp(10))
        layoutParams = fullWidth()
        addView(input)
        addView(clear)
    }
    val open = ImageView(this).apply {
        setImageResource(R.drawable.ic_set_keyboard)
        imageTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_text))
        scaleType = ImageView.ScaleType.CENTER
        background = rippleBackground(28, uiColor(R.color.key_enter_bg))
        contentDescription = getString(R.string.try_kibo)
        elevation = dp(6).toFloat()
    }
    fun show(asked: Boolean) {
        bar.isVisible = asked
        open.isVisible = !asked
    }
    val keyboard = getSystemService(InputMethodManager::class.java)
    open.setOnClickListener {
        show(true)
        input.requestFocus()
        keyboard.showSoftInput(input, 0)
    }
    clear.setOnClickListener {
        if (input.text.isNotEmpty()) return@setOnClickListener input.setText("")
        input.clearFocus()
        keyboard.hideSoftInputFromWindow(input.windowToken, 0)
        show(false)
    }
    return open to bar
}
