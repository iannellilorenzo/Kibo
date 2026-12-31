package com.iannox.kibo.panels

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.EditorCommand
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.keyboard.KeyboardTooltip
import com.iannox.kibo.themes.KeyboardPalette

/** What takes the keys' place. One value, so two panels can never be open at once. */
internal enum class Panel(
    /** What a screen reader calls it, null for the keys. */
    val title: Int?,
    /** The page of the settings that is about it. */
    val settingsPage: Int? = null
) {
    NONE(null),
    CLIPBOARD(R.string.tool_clipboard, R.string.page_clipboard),
    EMOJI(R.string.emoji, R.string.page_emoji),
    STICKERS(R.string.stickers, R.string.page_stickers),
    SYMBOLS(R.string.tool_symbols),
    MORE_WORDS(R.string.more_words),
    UNDO_HISTORY(R.string.tool_undo_history),
    TOOLS(R.string.tool_more),
    THEMES(R.string.tool_themes, R.string.page_appearance),

    /** The letter keys stay, typing into the search instead of the app. */
    EMOJI_SEARCH(R.string.search_emoji),
    CLIPBOARD_SEARCH(R.string.search_clipboard),
    STICKER_SEARCH(R.string.search_stickers),

    /** The same, for what is written in the app. */
    FIND_REPLACE(R.string.tool_find_replace),

    /** The same, for what a code is made of. */
    QR_CODE(R.string.tool_qr);

    val coversKeys: Boolean
        get() = this == CLIPBOARD || this == EMOJI || this == STICKERS || this == SYMBOLS || this == MORE_WORDS || this == UNDO_HISTORY || this == TOOLS || this == THEMES

    /** One to look for something in, where every row counts; over the clips the tools still serve the text. */
    val isForPicking: Boolean get() = this == EMOJI || this == STICKERS || this == SYMBOLS || this == TOOLS || this == THEMES
    val isSearch: Boolean get() = this == EMOJI_SEARCH || this == CLIPBOARD_SEARCH || this == STICKER_SEARCH || this == FIND_REPLACE || this == QR_CODE
}

/** What the panels and the toolbar may ask of the keyboard that shows them. */
internal interface PanelHost {
    /** The keyboard itself: popups anchor to it and stay within its width. */
    val view: View
    /** What a panel has of its width: less where one hand holds it. */
    val panelWidth: Int
    val palette: KeyboardPalette
    val tooltip: KeyboardTooltip
    val keyFont: Typeface
    val labelFont: Typeface
    val keyCornerRadiusPx: Float

    /** The background of a key in one of [KeySpec]'s STYLE_ constants. */
    fun keyBackground(style: Int): Drawable
    fun haptic(constant: Int)
    fun switchTo(panel: Panel)

    /** False when the app refused it. */
    fun perform(command: EditorCommand): Boolean

    /** Deletes once, then repeats like the keyboard's own backspace until [releaseBackspace]. */
    fun pressBackspace()
    fun releaseBackspace()
}

/** Switches at a tap, which is felt. */
internal fun PanelHost.tapTo(panel: Panel) {
    haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    switchTo(panel)
}

internal fun View.onTap(host: PanelHost, action: () -> Unit) = setOnClickListener {
    host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    action()
}

/** An icon of a panel's own bar. */
internal fun Context.panelIcon(icon: Int, description: Int, color: Int) = ImageView(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(color)
    scaleType = ImageView.ScaleType.CENTER
    contentDescription = context.getString(description)
}
