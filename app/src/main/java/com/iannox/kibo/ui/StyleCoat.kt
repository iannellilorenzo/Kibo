package com.iannox.kibo.ui

import android.graphics.Color

/** The colors of a page, of the boxes on it and of the buttons in them. */
internal data class StyleCoat(val page: Int, val surface: Int, val action: Int) {
    /**
     * These as the style of [look] wants them, with some of the [accent], as long as what is written in [ink] can be read on them.
     * The page and the surface [picked][isPicked] by the user are left as they are, but for the lines, which have no surface.
     */
    fun dressed(look: BoxLook, accent: Int, ink: Int, isPicked: Boolean = false): StyleCoat {
        val style = look.style
        val isLight = luminance(page) > 0.4f
        val isBlack = page == Color.BLACK
        val dressedPage = if (isBlack || isPicked) page else when (style) {
            UiStyle.MATERIAL -> page
            UiStyle.GLASS -> if (isLight) tone(accent, 0.08f, 0.98f) else blend(page, accent, 0.06f)
            UiStyle.OUTLINE -> if (isLight) blend(page, Color.WHITE, 0.6f) else blend(page, Color.BLACK, 0.3f)
            UiStyle.RAISED -> if (isLight) tone(accent, 0.09f, 0.92f) else tone(accent, 0.25f, 0.14f)
            UiStyle.BLOCKS -> tone(accent, if (isLight) 0.2f else 0.5f, if (isLight) 1f else 0.17f)
        }
        val dressedSurface = when {
            style == UiStyle.OUTLINE -> dressedPage
            isPicked || style == UiStyle.MATERIAL -> surface
            style == UiStyle.BLOCKS -> if (isLight) surface else tone(accent, 0.38f, if (isBlack) 0.16f else 0.28f)
            isLight -> surface
            style == UiStyle.RAISED -> tone(accent, 0.22f, if (isBlack) 0.14f else 0.27f)
            else -> blend(surface, accent, 0.05f)
        }
        val dressedAction = when (style) {
            UiStyle.MATERIAL -> action
            UiStyle.OUTLINE -> if (isLight) tone(accent, 0.12f, 1f) else blend(dressedPage, accent, 0.16f)
            UiStyle.BLOCKS -> tone(look.secondOf(accent), if (isLight) 0.45f else 0.65f, if (isLight) 1f else 0.4f)
            else -> when {
                look.second != BoxLook.AS_ACCENT -> tone(look.second, if (isLight) 0.28f else 0.5f, if (isLight) 0.98f else 0.42f)
                // All keys are of one glass, but for the one that confirms.
                style == UiStyle.GLASS -> if (isLight) tone(accent, 0.1f, 0.95f) else blend(dressedSurface, ink, 0.1f)
                isLight -> tone(accent, 0.2f, 0.97f)
                else -> tone(accent, 0.42f, if (isBlack) 0.3f else 0.4f)
            }
        }
        return StyleCoat(dressedPage, dressedSurface, if (contrast(ink, dressedAction) >= READABLE) dressedAction else action)
    }

    private companion object {
        const val READABLE = 4.5f
    }
}
