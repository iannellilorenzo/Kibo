package com.iannox.kibo

import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View

/** What takes the keys' place. One value, so two panels can never be open at once. */
internal enum class Panel {
    NONE,
    CLIPBOARD,
    EMOJI,

    /** The letter keys stay, typing into the emoji search instead of the app. */
    EMOJI_SEARCH;

    val coversKeys: Boolean get() = this == CLIPBOARD || this == EMOJI
}

/** What the clipboard and emoji panels may ask of the keyboard that shows them. */
internal interface PanelHost {
    /** The keyboard itself: popups anchor to it and stay within its width. */
    val view: View
    val palette: KeyboardPalette
    val tooltip: KeyboardTooltip
    val keyFont: Typeface
    val labelFont: Typeface
    val keyCornerRadiusPx: Float

    /** The background of a key in one of KeyboardView's STYLE_ constants. */
    fun keyBackground(style: Int): Drawable
    fun haptic(constant: Int)
    fun switchTo(panel: Panel)

    /** A KiboImeService.CMD_ command; false when the app refused it. */
    fun command(cmd: Int, text: String?): Boolean

    /** Deletes once, then repeats like the keyboard's own backspace until [releaseBackspace]. */
    fun pressBackspace()
    fun releaseBackspace()
}
