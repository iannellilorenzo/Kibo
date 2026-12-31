package com.iannox.kibo.ui

import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton

/** What is drawn in a [BoxLook], and can turn to one of the same style without being made anew. */
internal interface Styled {
    fun follow(look: BoxLook)
}

/** Has all there is from here down in [look], of the style it was made in: how strong it is changes at each step of a slider. */
internal fun View.follow(look: BoxLook) {
    (this as? Styled)?.follow(look)
    (background as? StyledBox)?.let { if (it.isBadge) it.look.center(this, now = look) }
    background?.follow(look)
    (this as? CompoundButton)?.buttonDrawable?.follow(look)
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).follow(look)
}

private fun Drawable.follow(look: BoxLook) {
    when (this) {
        is Styled -> follow(look)
        is StateListDrawable -> for (i in 0 until stateCount) getStateDrawable(i)?.follow(look)
        is LayerDrawable -> for (i in 0 until numberOfLayers) getDrawable(i)?.follow(look)
    }
}
