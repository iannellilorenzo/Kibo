package com.iannox.kibo.ui

import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton

/** What is drawn in a [BoxLook], and can turn to one of the same style without being made anew. */
internal interface Styled {
    fun follow(look: BoxLook)
}

/** A view that shows a look of its own, and not that of the screen it is on. */
internal interface LookSample

/** Has all there is from here down in [look], of the style it was made in: how strong it is changes at each step of a slider. */
internal fun View.follow(look: BoxLook) {
    if (this is LookSample) return
    (this as? Styled)?.follow(look)
    (background as? StyledBox)?.let { if (it.isBadge) it.look.center(this, now = look) }
    background?.follow(look)
    (this as? CompoundButton)?.buttonDrawable?.follow(look)
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).follow(look)
}

/** Draws again all the glass there is from here down, as the [light on it][GlassShine] or what is behind it has moved. */
internal fun View.relight() {
    // Those with a look have boxes in them, of the style of the screen.
    if (this is LookSample || this is Styled || background.isGlass() || (this as? CompoundButton)?.buttonDrawable is Styled) invalidate()
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).relight()
}

private fun Drawable?.isGlass(): Boolean = when (this) {
    is StyledBox -> look.style == UiStyle.GLASS
    // None of them, for what shows only while it is pressed.
    is StateListDrawable -> (current as Drawable?).isGlass()
    is DrawableWrapper -> drawable.isGlass()
    is LayerDrawable -> (0 until numberOfLayers).any { getDrawable(it).isGlass() }
    else -> false
}

private fun Drawable.follow(look: BoxLook) {
    when (this) {
        is Styled -> follow(look)
        is StateListDrawable -> for (i in 0 until stateCount) getStateDrawable(i)?.follow(look)
        is LayerDrawable -> for (i in 0 until numberOfLayers) getDrawable(i)?.follow(look)
    }
}
