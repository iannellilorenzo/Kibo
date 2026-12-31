package com.iannox.kibo.keyboard

import com.iannox.kibo.KiboImeService
import com.iannox.kibo.clipboard.CleanLinks
import com.iannox.kibo.clipboard.ClipAction
import com.iannox.kibo.clipboard.ClipCompletion
import com.iannox.kibo.clipboard.ClipEditActivity
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.qr.QrPictures
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.writing.EditHistory
import com.iannox.kibo.writing.FancyText
import com.iannox.kibo.writing.TextFormat
import com.iannox.kibo.writing.TextLines

/** What a toolbar button does. */
sealed interface ToolAction

/** Tools the keyboard carries out itself, without touching the text field. */
enum class KeyboardTool(
    /** What it opens over the keys, or closes. */
    internal val panel: Panel? = null
) : ToolAction {
    CLIPBOARD(Panel.CLIPBOARD), EMOJI(Panel.EMOJI), STICKERS(Panel.STICKERS), SYMBOLS(Panel.SYMBOLS),
    FIND_REPLACE(Panel.FIND_REPLACE), QR_CODE(Panel.QR_CODE), UNDO_HISTORY(Panel.UNDO_HISTORY), THEMES(Panel.THEMES),
    /** All the others, by name. */
    MORE(Panel.TOOLS),
    VOICE, ONE_HANDED, FLOATING, RESIZE, INCOGNITO, SETTINGS, CHANGE_KEYBOARD, NEXT_LANGUAGE, HIDE_KEYBOARD,
    /** Only while a key is held: see [KeysTrackpad]. */
    TRACKPAD
}

/** What the keyboard asks KiboImeService to do to the text field. */
sealed interface EditorCommand

/** Editing tools without an argument. A held [repeats] tool runs again until the finger lifts. */
enum class EditorTool(val repeats: Boolean = false) : EditorCommand, ToolAction {
    UNDO,
    REDO,
    CURSOR_LEFT(repeats = true),
    CURSOR_RIGHT(repeats = true),
    WORD_LEFT,
    WORD_RIGHT,
    LINE_START,
    LINE_END,
    LINE_UP(repeats = true),
    LINE_DOWN(repeats = true),
    TOGGLE_SELECT,
    SELECT_WORD,
    SELECT_ALL,
    CUT,
    COPY,
    PASTE,
    FORWARD_DELETE(repeats = true),
    /** Where Enter would send too. */
    NEW_LINE,
    BOLD,
    ITALIC,
    STRIKETHROUGH
}

/** The next moves of the cursor select no more; what is selected stays so. */
data object StopSelecting : EditorCommand

/** Undoes or redoes one step on the way to [step], or to the text before all of them: see [EditHistory.moveTowards]. */
data class MoveTowards(val step: EditHistory.Step?) : EditorCommand

/** Text that replaces the selection: an emoji, a long-press alternative, a clip. */
data class CommitText(val text: String) : EditorCommand

/** Pastes [text], a clip or a part of one, with the links in it as [CleanLinks] leaves them if the user likes. */
data class PasteCopied(val text: String) : EditorCommand

/** Writes a clip in place of the start of it that was typed. */
internal data class CompleteClip(val completion: ClipCompletion) : EditorCommand

/** Tidies the selected lines. */
internal data class Tidy(val action: TextLines.Action) : EditorCommand

/** Leaves the app for the one [action] needs; it answers false if there is none. */
internal data class Start(val action: ClipAction) : EditorCommand

/** Lets the user change the clip with this [id], and [text] in it, before it is pasted: see [ClipEditActivity]. */
data class EditClip(val id: Long, val text: String) : EditorCommand

/** Puts the selected text in its next case; nothing happens, and it answers false, with none selected. */
data object ChangeCase : EditorCommand

/** Puts the selected text in a style, or takes it out of it, in the apps [TextFormat] knows. */
internal data class Format(val style: TextFormat.Style) : EditorCommand

/** A clipboard image, by its file name in [KiboClipboardProvider.getImagesDir]. */
data class PasteImage(val fileName: String) : EditorCommand

/** One of [QrPictures], by the name of its file. */
internal data class SendCode(val name: String) : EditorCommand

/** One of [Stickers], by the name of its file; [byWord] if one of its [StickerWords] offered it. */
data class SendSticker(val name: String, val byWord: Boolean = false) : EditorCommand

/** Puts the selected text in letters of [style], or takes it out of them. */
internal data class Decorate(val style: FancyText.Style) : EditorCommand
