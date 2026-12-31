package com.iannox.kibo.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.themes.KeyboardPalette

// The shorthands Kibo's screens and panels are written with, since every view is built in code.

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

internal val MEDIUM_FONT: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

internal fun Context.column(init: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    init()
}

/** Its children are centered on one another, whatever their heights. */
internal fun Context.row(init: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    init()
}

/** [text] with [button] at its end, or [under][isUnder] it, as in a large font. */
internal fun Context.withButton(text: View, button: View, isUnder: Boolean = hasLargeFont) = row {
    if (isUnder) {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
        text.layoutParams = fullWidth()
    }
    addView(text)
    addView(button)
}

/** The theme's own font for a null [font]. */
internal fun Context.textView(
    text: CharSequence,
    sizeSp: Float,
    font: Typeface? = null,
    color: Int = uiColor(R.color.key_text),
    init: TextView.() -> Unit = {}
) = TextView(this).apply {
    this.text = text
    textSize = sizeSp
    if (font != null) typeface = font
    setTextColor(color)
    init()
}

/** A button without the platform's capitals; its padding and smallest size stay the platform's until set. */
internal fun Context.textButton(
    label: String,
    sizeSp: Float,
    font: Typeface = Typeface.DEFAULT_BOLD,
    onClick: () -> Unit
) = Button(this).apply {
    text = label
    isAllCaps = false
    textSize = sizeSp
    typeface = font
    minimumWidth = 0
    minimumHeight = 0
    // Its shadow, for the flat buttons of Android, is all wrong under a box of another shape.
    stateListAnimator = null
    setOnClickListener { onClick() }
}

internal fun fullWidth(height: Int = WRAP) = LinearLayout.LayoutParams(MATCH, height)

internal fun wrapped(height: Int = WRAP) = LinearLayout.LayoutParams(WRAP, height)

/** An equal share of the width its siblings leave. */
internal fun stretched(height: Int = WRAP) = LinearLayout.LayoutParams(0, height, 1f)

internal fun square(size: Int) = LinearLayout.LayoutParams(size, size)

/** Changes the margins of the layout params a view already has. */
internal fun <V : View> V.margins(change: ViewGroup.MarginLayoutParams.() -> Unit): V = apply {
    (layoutParams as ViewGroup.MarginLayoutParams).change()
}

/** Shown, or gone from the layout too. */
internal var View.isVisible: Boolean
    get() = visibility == View.VISIBLE
    set(value) {
        visibility = if (value) View.VISIBLE else View.GONE
    }

internal fun TextView.onTextChanged(action: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: Editable?) = action(s?.toString().orEmpty())
})

/** Keeps what is inside clear of the system bars and of the keyboard. */
internal fun View.padForSystemBarsAndKeyboard() = setOnApplyWindowInsetsListener { v, insets ->
    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
    val ime = insets.getInsets(WindowInsets.Type.ime())
    v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
    insets
}

internal fun oval(color: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

/**
 * In the [style][UiStyle] of where it is. One that [floats][isFloating] over other things does not let them through;
 * [isSunken] is as in [StyledBox].
 */
internal fun Context.roundedBox(
    color: Int, radiusDp: Int, bottomRadiusDp: Int = radiusDp, isFloating: Boolean = false, isPressed: Boolean = false,
    isSunken: Boolean = false
): GradientDrawable {
    val top = dp(cornersOf(radiusDp)).toFloat()
    val bottom = dp(cornersOf(bottomRadiusDp)).toFloat()
    // Neither a thin bar nor a tint has anything to be made of.
    if (maxOf(radiusDp, bottomRadiusDp) < 4 || Color.alpha(color) < 255) return plainBox(color, top, bottom)
    val look = BoxLook.of(this)
    if (!isScreen()) return styledBox(look, color, top, bottom, inkOver(color), lineOfKeys(look), isSunken = isSunken)
    val fillIn = if (isSurface(color) && !isFloating) { now: BoxLook -> now.surface(color) } else null
    val fill = fillIn?.invoke(look) ?: color
    return styledBox(look, fill, top, bottom, uiColor(R.color.key_text), uiColor(R.color.key_enter_bg), isPressed, isSunken, fillIn)
}

private fun Context.lineOfKeys(look: BoxLook) = if (look.style == UiStyle.MATERIAL) 0 else KeyboardPalette.plain(this).keyEnterBg

/** How round a box meant to be [radiusDp] is, in the [style][UiStyle] of the screen it is on. */
internal fun Context.cornersOf(radiusDp: Int): Int = if (isScreen()) BoxLook.ofScreens(this).style.radiusOnScreen(radiusDp) else radiusDp

/** What the icon that is [number] in a list stands on: a tint of the accent, or in the other styles one of the colors all around it. */
internal fun ImageView.setListBadge(number: Int) {
    val accent = context.uiColor(R.color.key_enter_bg)
    if (BoxLook.of(context).style == UiStyle.MATERIAL) return setBadge(withAlpha(accent, 0x26))
    val color = turned(accent, number * BADGE_HUE)
    val isLight = luminance(context.uiColor(R.color.key_bg)) > 0.4f
    imageTintList = ColorStateList.valueOf(if (isLight) tone(color, 0.75f, 0.4f) else tone(color, 0.25f, 1f))
    setBadge(if (isLight) tone(color, 0.3f, 1f) else tone(color, 0.55f, 0.4f), line = color)
}

private const val BADGE_HUE = 47f

/** What a number or an icon of Kibo's screens stands on: a circle, or a box in the styles that have one. [color] may be a tint. */
internal fun View.setBadge(color: Int, line: Int = context.uiColor(R.color.key_enter_bg)) {
    val look = BoxLook.of(context)
    if (look.style == UiStyle.MATERIAL) {
        background = oval(color)
        return
    }
    val radius = context.dp(look.style.radiusOnScreen(40)).toFloat()
    val fill = blend(context.uiColor(R.color.key_bg), opaque(color), Color.alpha(color) / 255f)
    background = StyledBox(look, fill, radius, radius, context.uiColor(R.color.key_text), line).apply { isBadge = true }
    look.center(this)
}

/** All is as in [StyledBox]. */
internal fun styledBox(
    look: BoxLook, fill: Int, top: Float, bottom: Float, ink: Int, accent: Int, isPressed: Boolean = false, isSunken: Boolean = false,
    fillIn: ((BoxLook) -> Int)? = null
): GradientDrawable =
    if (look.style == UiStyle.MATERIAL) plainBox(fill, top, bottom) else StyledBox(look, fill, top, bottom, ink, accent, isPressed, isSunken, fillIn)

/** Tells a [styledBox] that its view is in a window of its own, at [x], [y] over [floor], for glass to show what is there. */
internal fun Drawable.floatOver(floor: View, x: Int, y: Int) {
    (this as? StyledBox)?.floatOver(floor, x.toFloat(), y.toFloat())
}

private fun plainBox(color: Int, top: Float, bottom: Float) = GradientDrawable().apply {
    roundCorners(top, bottom)
    setColor(color)
}

internal fun GradientDrawable.roundCorners(top: Float, bottom: Float) {
    // Views clip to the outline of a single radius only, before Android 13.
    if (top == bottom) cornerRadius = top
    else cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
}

internal fun Context.rippleBackground(
    radiusDp: Int,
    fill: Int = Color.TRANSPARENT,
    bottomRadiusDp: Int = radiusDp
): RippleDrawable {
    val box = roundedBox(fill, radiusDp, bottomRadiusDp)
    // Thick ones go down, as the keys do.
    val goesDown = isScreen() && Color.alpha(fill) == 255 && BoxLook.ofScreens(this).style.isThick
    val content = if (!goesDown) box else StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), roundedBox(fill, radiusDp, bottomRadiusDp, isPressed = true))
        addState(intArrayOf(), box)
    }
    val mask = plainBox(Color.WHITE, dp(cornersOf(radiusDp)).toFloat(), dp(cornersOf(bottomRadiusDp)).toFloat())
    return RippleDrawable(ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x1F)), content, mask)
}

/** Out of where it is, to go elsewhere. */
internal fun <T : View> T.detached(): T = apply { (parent as? ViewGroup)?.removeView(this) }
