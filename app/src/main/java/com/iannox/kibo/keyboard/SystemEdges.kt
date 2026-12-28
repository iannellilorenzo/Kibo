package com.iannox.kibo.keyboard

import android.graphics.Color
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.iannox.kibo.themes.isNight
import com.iannox.kibo.ui.dp

/** Keeps the keys of [view] clear of what the system draws over it, and that readable there. */
internal class SystemEdges(private val view: View) {
    private val context = view.context
    private val sidePx = context.dp(4)
    private var extraBottomPx = 0

    init {
        view.setPadding(sidePx, context.dp(4), sidePx, context.dp(BOTTOM_DP))
    }

    fun reloadPreferences() {
        extraBottomPx = context.dp(KeyboardSettings.KEYBOARD_BOTTOM_PAD_DP.get(context))
    }

    /** The system draws its own keys over the keyboard, white unless told that it is light. */
    fun matchNavigationIcons(background: Int, floating: Boolean) {
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        // Under a floating keyboard it is the app's background, which most likely looks as the phone does.
        val isLight = if (floating) !context.isNight() else Color.luminance(background) > 0.5f
        view.windowInsetsController?.setSystemBarsAppearance(if (isLight) lightBars else 0, lightBars)
    }

    fun apply(insets: WindowInsets?, floating: Boolean) {
        if (floating) return view.setPadding(sidePx, view.paddingTop, sidePx, 0)
        val mask = WindowInsets.Type.navigationBars() or
            WindowInsets.Type.mandatorySystemGestures() or
            WindowInsets.Type.tappableElement() or
            WindowInsets.Type.displayCutout()
        val root = view.rootWindowInsets
        val bottom = maxOf(insets.of(mask).bottom, root.of(mask).bottom) + context.dp(BOTTOM_DP) + extraBottomPx

        // The window spans the whole width, notch strip included, so the background fills it;
        // only the keys step aside from a cutout or a side navigation bar in landscape.
        val sides = (insets ?: root).of(WindowInsets.Type.displayCutout() or WindowInsets.Type.navigationBars())
        val left = sidePx + sides.left
        val right = sidePx + sides.right
        if (view.paddingBottom != bottom || view.paddingLeft != left || view.paddingRight != right) {
            view.setPadding(left, view.paddingTop, right, bottom)
        }
    }

    private fun WindowInsets?.of(mask: Int): Insets = this?.getInsetsIgnoringVisibility(mask) ?: Insets.NONE

    private companion object {
        const val BOTTOM_DP = 6
    }
}
