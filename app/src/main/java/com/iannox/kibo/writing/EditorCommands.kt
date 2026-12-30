package com.iannox.kibo.writing

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.iannox.kibo.clipboard.ClipCompletion
import com.iannox.kibo.clipboard.ClipEditActivity
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.clipboard.ClipboardSync
import com.iannox.kibo.keyboard.ChangeCase
import com.iannox.kibo.keyboard.CommitText
import com.iannox.kibo.keyboard.CompleteClip
import com.iannox.kibo.keyboard.Decorate
import com.iannox.kibo.keyboard.EditClip
import com.iannox.kibo.keyboard.EditorCommand
import com.iannox.kibo.keyboard.EditorTool
import com.iannox.kibo.keyboard.Format
import com.iannox.kibo.keyboard.MoveTowards
import com.iannox.kibo.keyboard.PasteCopied
import com.iannox.kibo.keyboard.PasteImage
import com.iannox.kibo.keyboard.SendCode
import com.iannox.kibo.keyboard.SendSticker
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.keyboard.StopSelecting
import com.iannox.kibo.keyboard.Tidy
import com.iannox.kibo.pictures.PictureSender

/** Carries out on the field what the keyboard asks for beyond its keys: tools, pastes, pictures and styles. */
internal class EditorCommands(
    private val context: Context,
    private val writer: WordWriter,
    private val cursorEditor: CursorEditor,
    private val history: EditHistory,
    private val lostText: LostText,
    private val clipboard: ClipboardSync,
    private val pictures: PictureSender,
    private val field: () -> EditorInfo?,
    /** That copy was used, and is offered no more. */
    private val onPasted: (String) -> Unit
) {
    /** False when it changed nothing. */
    fun perform(ic: InputConnection, command: EditorCommand): Boolean {
        // Every press of Shift asks for it: with nothing selected the last word must not notice.
        if (command is ChangeCase) return cursorEditor.changeCase(ic).also { if (it) writer.interrupt() }
        // A new line ends the word at the cursor, as Enter does: it needs what the last key left.
        // A sticker may take the place of a swiped word, still to be told from the others.
        if (command != EditorTool.NEW_LINE && command !is SendSticker) writer.interrupt()
        return when (command) {
            ChangeCase -> false
            is EditorTool -> run(ic, command)
            StopSelecting -> {
                cursorEditor.stopSelecting()
                true
            }
            is MoveTowards -> history.moveTowards(ic, command.step) && afterHistoryEdit()
            // A paste replaces the selection, so the anchor and the word being predicted go with it.
            is CommitText -> paste(ic, command.text)
            is PasteCopied -> paste(ic, ClipboardSettings.cleanLinks(context, command.text)).also { onPasted(command.text) }
            is CompleteClip -> complete(ic, command.completion)
            is Start -> start(command)
            is EditClip -> edit(command)
            is Format -> {
                val marks = TextFormat.marksOf(field()?.packageName) ?: return false
                cursorEditor.format(ic, marks, command.style)
            }
            is Decorate -> cursorEditor.decorate(ic, command.style)
            is Tidy -> cursorEditor.tidy(ic, command.action)
            is PasteImage -> pictures.pasteCopied(ic, command.fileName)
            is SendCode -> pictures.sendCode(ic, command.name)
            is SendSticker -> sendSticker(ic, command)
        }
    }

    private fun sendSticker(ic: InputConnection, sticker: SendSticker): Boolean {
        val glided = writer.takeGlided(ic)
        writer.interrupt()
        val sent = pictures.sendSticker(ic, sticker.name)
        if (sent && sticker.byWord && pictures.dropCallingWord(ic, sticker.name)) writer.onCallingWordDropped(glided)
        return sent
    }

    fun paste(ic: InputConnection, text: String): Boolean {
        cursorEditor.stopSelecting()
        // In a batch, or Undo would take the word typed before it too.
        ic.beginBatchEdit()
        ic.commitText(text, 1)
        ic.endBatchEdit()
        writer.onPasted()
        return true
    }

    private fun complete(ic: InputConnection, clip: ClipCompletion): Boolean {
        // The app may have changed it since it was offered.
        val typed = ic.getTextBeforeCursor(clip.typed, 0)?.toString()
        if (!clip.follows(typed)) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(clip.typed, 0)
        paste(ic, ClipboardSettings.cleanLinks(context, clip.text))
        ic.endBatchEdit()
        return true
    }

    private fun start(command: Start): Boolean = try {
        context.startActivity(command.action.intent(context))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun edit(clip: EditClip): Boolean {
        context.startActivity(
            Intent(context, ClipEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(ClipEditActivity.EXTRA_CLIP, clip.id)
                .putExtra(ClipEditActivity.EXTRA_APP, field()?.packageName)
        )
        // Offered on, it would take the place of the words to edit it with.
        onPasted(clip.text)
        return true
    }

    private fun run(ic: InputConnection, tool: EditorTool): Boolean = when (tool) {
        EditorTool.UNDO -> if (history.undo(ic) || lostText.putBackEmptied(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z)
        EditorTool.REDO -> if (history.redo(ic)) afterHistoryEdit() else sendCtrlShortcut(ic, KeyEvent.KEYCODE_Z, shift = true)
        EditorTool.CURSOR_LEFT -> cursorEditor.moveBy(ic, -1)
        EditorTool.CURSOR_RIGHT -> cursorEditor.moveBy(ic, 1)
        EditorTool.WORD_LEFT -> cursorEditor.moveByWord(ic, forward = false)
        EditorTool.WORD_RIGHT -> cursorEditor.moveByWord(ic, forward = true)
        EditorTool.LINE_START -> cursorEditor.moveToLineEdge(ic, toEnd = false)
        EditorTool.LINE_END -> cursorEditor.moveToLineEdge(ic, toEnd = true)
        EditorTool.LINE_UP -> takesLines() && cursorEditor.moveByLine(ic, down = false)
        EditorTool.LINE_DOWN -> takesLines() && cursorEditor.moveByLine(ic, down = true)
        EditorTool.TOGGLE_SELECT -> cursorEditor.toggleSelecting(ic)
        EditorTool.SELECT_WORD -> cursorEditor.selectWord(ic)
        EditorTool.SELECT_ALL -> cursorEditor.selectAll(ic)
        // The copied text reaches the panel through ClipboardSync, once the app has set the clip.
        EditorTool.CUT -> ic.performContextMenuAction(android.R.id.cut).also { cursorEditor.stopSelecting() }
        EditorTool.COPY -> ic.performContextMenuAction(android.R.id.copy)
        EditorTool.PASTE -> pasteLastCopied(ic)
        EditorTool.FORWARD_DELETE -> {
            cursorEditor.stopSelecting()
            cursorEditor.deleteCharAfter(ic)
        }
        EditorTool.NEW_LINE -> writer.startLine()
        EditorTool.BOLD -> format(ic, TextFormat.Style.BOLD, KeyEvent.KEYCODE_B)
        EditorTool.ITALIC -> format(ic, TextFormat.Style.ITALIC, KeyEvent.KEYCODE_I)
        EditorTool.STRIKETHROUGH -> format(ic, TextFormat.Style.STRIKETHROUGH, KeyEvent.KEYCODE_X, shift = true)
    }

    private fun afterHistoryEdit(): Boolean {
        writer.onHistoryEdit()
        return true
    }

    private fun pasteLastCopied(ic: InputConnection): Boolean {
        cursorEditor.stopSelecting()
        clipboard.offered?.let { onPasted(it.text) }
        val copied = clipboard.currentClipText()
        val clean = copied?.let { ClipboardSettings.cleanLinks(context, it) }
        if (clean != null && clean != copied) return paste(ic, clean)
        // The app pastes what was copied as it is, with its style if it has one.
        if (copied != null) history.expectPaste(copied)
        return ic.performContextMenuAction(android.R.id.paste)
    }

    /** In a field of one line an arrow goes elsewhere, as to the addresses a browser suggests. */
    private fun takesLines(): Boolean {
        val lines = EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or EditorInfo.TYPE_TEXT_FLAG_IME_MULTI_LINE
        return (field()?.inputType ?: 0) and lines != 0
    }

    /** With the marks the app reads, or else with the [shortcut] a hardware keyboard has for it. */
    private fun format(ic: InputConnection, style: TextFormat.Style, shortcut: Int, shift: Boolean = false): Boolean {
        val marks = TextFormat.marksOf(field()?.packageName) ?: return sendCtrlShortcut(ic, shortcut, shift)
        return cursorEditor.formatWord(ic, marks, style)
    }

    /**
     * What a hardware keyboard sends, as for undo (Ctrl+Z) and redo (Ctrl+Shift+Z): Chrome, WebViews
     * and Android's text fields all take those, once Kibo's own history has nothing left.
     */
    private fun sendCtrlShortcut(ic: InputConnection, keyCode: Int, shift: Boolean = false): Boolean {
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        return ic.pressKey(keyCode, meta)
    }
}
