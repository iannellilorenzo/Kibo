package com.iannox.kibo.bar

import android.content.Context
import android.view.View
import com.iannox.kibo.clipboard.ClipAction
import com.iannox.kibo.clipboard.ClipFolder
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipOffer
import com.iannox.kibo.clipboard.ClipPieces
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines

/** One thing the suggestion bar offers in place of words. */
internal sealed interface BarOffer {
    /** For the selected text. */
    data class Mark(val style: TextFormat.Style) : BarOffer
    data class Lines(val action: TextLines.Action) : BarOffer
    data class Letters(val style: FancyText.Style) : BarOffer
    data object PinSelected : BarOffer

    /** What was being written here before the app lost it. */
    data class Lost(val text: String) : BarOffer

    /** A view another app draws for the field, a tap away from filling it. */
    data class Inline(val view: View) : BarOffer

    /** For the calendar or the clock. */
    data class Moment(val action: ClipAction) : BarOffer
    data class Copied(val text: String) : BarOffer

    /** Where to pin a held [Copied] text: in [folder], a new one, or none. */
    data class Pin(val text: String) : BarOffer
    data class PinIn(val folder: ClipFolder, val text: String) : BarOffer
    data class PinInNew(val text: String) : BarOffer
    data object PinNot : BarOffer
}

/** What there is to offer, and whether it still matters more than words. What changes it tells whether it did. */
internal class OfferState(private val context: Context) {
    private var inline: List<View> = emptyList()
    // The user typed on past them: words, once there are any, matter more.
    private var wordsFirst = false

    private var marks = false
    private var letters = false
    private var pins = false
    private var lines = emptyList<TextLines.Action>()
    private val isForSelection get() = marks || letters || pins || lines.isNotEmpty()

    private var lost: String? = null

    private var copied: ClipOffer.Copied? = null
    /** What it was likely copied for, then all of it. */
    private var copiedPieces: List<String> = emptyList()
    private var copiedMoment: ClipAction? = null
    // Written on without pasting it: not what this field was waiting for.
    private var copiedPassed = false
    /** A text to pin, once the user says where. */
    private var held: String? = null
    private val showsCopied get() = copied != null && !copiedPassed

    private val hasOwn get() = isForSelection || lost != null || showsCopied || held != null
    val hasAny get() = hasOwn || inline.isNotEmpty()

    /** Whether they take the place of the words, if the bar [hasWords]. */
    fun replaceWords(hasWords: Boolean) = hasOwn || inline.isNotEmpty() && !(wordsFirst && hasWords)

    /** In the order they are shown in. */
    fun all(): List<BarOffer> = held?.let(::placesFor) ?: buildList {
        if (marks) TextFormat.Style.entries.mapTo(this, BarOffer::Mark)
        lines.mapTo(this, BarOffer::Lines)
        lost?.let { add(BarOffer.Lost(it)) }
        inline.mapTo(this, BarOffer::Inline)
        if (showsCopied) {
            copiedMoment?.let { add(BarOffer.Moment(it)) }
            copiedPieces.mapTo(this, BarOffer::Copied)
        }
        if (pins) add(BarOffer.PinSelected)
        // The many letters come last: text is also selected to paste over it.
        if (letters) FancyText.Style.entries.mapTo(this, BarOffer::Letters)
    }

    private fun placesFor(text: String): List<BarOffer> = buildList {
        val clip = ClipboardHistory.textClip(context, text)
        add(BarOffer.PinNot)
        if (clip?.pinned != true) add(BarOffer.Pin(text))
        ClipFolders.all(context).filter { it.id != clip?.folder }.mapTo(this) { BarOffer.PinIn(it, text) }
        add(BarOffer.PinInNew(text))
    }

    /** Asks where to pin [text], or no longer with null. */
    fun hold(text: String?) {
        held = text
    }

    fun setInline(views: List<View>) {
        inline = views
        wordsFirst = false
    }

    fun setForSelection(marks: Boolean, letters: Boolean, lines: List<TextLines.Action>, pins: Boolean): Boolean {
        val same = marks == this.marks && letters == this.letters && pins == this.pins && lines == this.lines
        // Another text may be selected by now than the one held.
        if (same && !(pins && held != null)) return false
        this.marks = marks
        this.letters = letters
        this.pins = pins
        held = null
        this.lines = lines
        return true
    }

    fun setCopied(next: ClipOffer.Copied?): Boolean {
        if (next === copied) return false
        copied = next
        val parts = if (next != null && ClipboardSettings.CLIPBOARD_PIECES.get(context)) ClipPieces.of(next.text) else emptyList()
        copiedPieces = parts.take(MAX_PIECES) + listOfNotNull(next?.text)
        copiedMoment = next?.let { ClipAction.timely(context, it.text, it.copiedAtMs, inBar = true) }
        copiedPassed = false
        held = null
        return true
    }

    fun setLost(text: String?): Boolean {
        if (text == lost) return false
        lost = text
        return true
    }

    /** Another field may be the one the copied text is for. */
    fun startField(): Boolean {
        val changes = copiedPassed || held != null
        copiedPassed = false
        held = null
        return changes
    }

    /** Something was written. */
    fun passOn(): Boolean {
        wordsFirst = true
        if (!showsCopied && lost == null && held == null) return false
        copiedPassed = true
        held = null
        lost = null
        return true
    }

    private companion object {
        const val MAX_PIECES = 3
    }
}
