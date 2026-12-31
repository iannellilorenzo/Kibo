package com.iannox.kibo.keyboard

import android.view.View
import com.iannox.kibo.bar.MoreWordsPanel
import com.iannox.kibo.clipboard.ClipStore
import com.iannox.kibo.clipboard.ClipboardPanel
import com.iannox.kibo.emoji.EmojiPanel
import com.iannox.kibo.panels.KeysTarget
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.SymbolsPanel
import com.iannox.kibo.panels.UndoHistoryPanel
import com.iannox.kibo.qr.QrMaker
import com.iannox.kibo.stickers.StickersPanel
import com.iannox.kibo.themes.ThemesPanel
import com.iannox.kibo.writing.EditHistory
import com.iannox.kibo.writing.FindReplace
import com.iannox.kibo.writing.WrittenText

/** What is open in the keys' place, or has them write in it instead of the app. */
internal class KeyboardPanels(private val host: PanelHost, clips: ClipStore, private val buildTools: (heightPx: Int) -> View) {
    val clipboard = ClipboardPanel(host, clips)
    private val emoji = EmojiPanel(host)
    private val stickers = StickersPanel(host)
    private val symbols = SymbolsPanel(host)
    val moreWords = MoreWordsPanel(host)
    private val themes = ThemesPanel(host) { onThemePicked?.invoke() }

    /** Has the whole keyboard look as what was picked; set by the service. */
    var onThemePicked: (() -> Unit)? = null

    /** Null where they are not to be seen, as in a password; set by the service. */
    var undoSteps: () -> EditHistory.Steps? = { null }
    val undoHistory = UndoHistoryPanel(host) { undoSteps() }

    /** What is written in the field, for [finder] and [qrMaker]; set by the service. */
    var writtenText: WrittenText? = null
    private val finder = FindReplace(host) { writtenText }
    private val qrMaker = QrMaker(host, { writtenText }, clips::entries)

    var open = Panel.NONE
        private set

    /** What the keys write in instead of the app, if anything. */
    val target: KeysTarget?
        get() = when (open) {
            Panel.FIND_REPLACE -> finder
            Panel.QR_CODE -> qrMaker
            Panel.EMOJI_SEARCH -> emoji.search
            Panel.CLIPBOARD_SEARCH -> clipboard.search
            Panel.STICKER_SEARCH -> stickers.search
            else -> null
        }

    fun reloadPreferences() {
        if (open == Panel.QR_CODE) qrMaker.reloadStyle()
    }

    /** Every change goes through here, so leaving a panel always cleans up after it. False when [panel] was open already. */
    fun show(panel: Panel): Boolean {
        if (panel == open) return false
        if (open == Panel.CLIPBOARD) clipboard.onClosed()
        emoji.dismissVariants()
        open = panel
        if (panel != Panel.STICKERS) stickers.leave()
        return true
    }

    /** The same, by the user and in the same field. */
    fun switchTo(panel: Panel): Boolean {
        // Not when the field is another one, where the place found would be anywhere.
        if (open == Panel.FIND_REPLACE && panel != open) finder.finish()
        return show(panel)
    }

    /** Opens [panel] from the start, or closes it when it is already open. */
    fun toggle(panel: Panel): Boolean {
        if (panel == open) return switchTo(Panel.NONE)
        if (panel == Panel.FIND_REPLACE) finder.start()
        if (panel == Panel.QR_CODE) qrMaker.start()
        if (panel == Panel.THEMES) themes.scrollToStart()
        return switchTo(panel)
    }

    /** What goes in the keys' place, null for the keys themselves. */
    fun build(heightPx: Int): View? = when (open) {
        Panel.CLIPBOARD -> clipboard.build(heightPx)
        Panel.EMOJI -> emoji.build(heightPx)
        Panel.STICKERS -> stickers.build(heightPx)
        Panel.SYMBOLS -> symbols.build(heightPx)
        Panel.MORE_WORDS -> moreWords.build(heightPx)
        Panel.UNDO_HISTORY -> undoHistory.build(heightPx)
        Panel.TOOLS -> buildTools(heightPx)
        Panel.THEMES -> themes.build(heightPx)
        else -> null
    }

    /** The views are about to go. */
    fun detach() {
        clipboard.detach()
        stickers.detach()
        undoHistory.detach()
        themes.detach()
    }

    fun onDetachedFromWindow() {
        clipboard.stopTicker()
        // A view replaced by onCreateInputView never sees onWindowHidden, which clears its popups and closes its panel.
        emoji.dismissVariants()
        stickers.stopSound()
    }
}
