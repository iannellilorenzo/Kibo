package com.iannox.kibo

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

class KiboImeService : InputMethodService() {

    private var keyboardView: KeyboardView? = null

    override fun onCreate() {
        super.onCreate()
        KiboPrefs.syncToRust(this)
    }

    override fun onCreateInputView(): View {
        val kb = KeyboardView(this) { action, payload ->
            handleRustCommand(action, payload)
        }
        keyboardView = kb
        return kb
    }

    override fun onWindowShown() {
        super.onWindowShown()
        KiboPrefs.syncToRust(this)
        keyboardView?.reloadPreferences()
        keyboardView?.refreshInsets()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        KiboPrefs.syncToRust(this)
        val inputType = info?.inputType ?: 0
        val imeOptions = info?.imeOptions ?: 0
        KrustBridge.syncEditorInfo(inputType, imeOptions)
        keyboardView?.reloadPreferences()
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
    }

    private fun handleRustCommand(action: Int, payload: Int): Boolean {
        val ic = currentInputConnection ?: return false
        return when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                val text = String(Character.toChars(payload))
                ic.commitText(text, 1)
                true
            }
            KrustBridge.ACTION_BACKSPACE -> {
                val selected = ic.getSelectedText(0)
                if (selected.isNullOrEmpty()) {
                    ic.deleteSurroundingText(1, 0)
                } else {
                    ic.commitText("", 1)
                }
                true
            }
            KrustBridge.ACTION_DELETE_WORD -> deleteWordBeforeCursor(ic)
            KrustBridge.ACTION_MOVE_CURSOR -> moveCursorClamped(ic, payload)
            KrustBridge.ACTION_ENTER -> {
                val editorInfo = currentInputEditorInfo
                val imeAction = editorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                    ?: EditorInfo.IME_ACTION_UNSPECIFIED
                val isMultiLine = (editorInfo?.inputType ?: 0) and
                        EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE != 0

                if (!isMultiLine && imeAction != EditorInfo.IME_ACTION_NONE &&
                    imeAction != EditorInfo.IME_ACTION_UNSPECIFIED
                ) {
                    ic.performEditorAction(imeAction)
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                true
            }
            else -> false
        }
    }

    private fun deleteWordBeforeCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }

        val before = ic.getTextBeforeCursor(64, 0) ?: return false
        if (before.isEmpty()) return false

        var i = before.length - 1
        while (i >= 0 && before[i].isWhitespace()) {
            i--
        }
        if (i >= 0) {
            if (before[i].isLetterOrDigit() || before[i] == '_') {
                while (i >= 0 && (before[i].isLetterOrDigit() || before[i] == '_')) {
                    i--
                }
            } else {
                while (i >= 0 && !before[i].isWhitespace() && !before[i].isLetterOrDigit()) {
                    i--
                }
            }
        }

        val deleteCount = before.length - 1 - i
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
            return true
        }
        return false
    }

    // Clamp cursor indices directly inside the active text buffer instead of dispatching
    // DPAD key events, which otherwise leak focus to adjacent UI widgets at text boundaries.
    private fun moveCursorClamped(ic: InputConnection, steps: Int): Boolean {
        if (steps == 0) return false

        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted?.text != null) {
            val len = extracted.text.length
            val start = extracted.selectionStart.coerceIn(0, len)
            val end = extracted.selectionEnd.coerceIn(0, len)
            val currentPos = if (steps > 0) maxOf(start, end) else minOf(start, end)
            val targetPos = (currentPos + steps).coerceIn(0, len)
            if (targetPos == currentPos) return false
            ic.setSelection(targetPos, targetPos)
            return true
        }

        val beforeLen = ic.getTextBeforeCursor(4096, 0)?.length ?: return false
        val afterLen = ic.getTextAfterCursor(4096, 0)?.length ?: 0
        val totalLen = beforeLen + afterLen
        val targetPos = (beforeLen + steps).coerceIn(0, totalLen)
        if (targetPos == beforeLen) return false
        ic.setSelection(targetPos, targetPos)
        return true
    }
}