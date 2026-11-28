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

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onWindowShown() {
        super.onWindowShown()
        KiboPrefs.syncToRust(this)
        keyboardView?.reloadPreferences()
        keyboardView?.refreshInsets()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        KiboPrefs.syncToRust(this)
        val pkg = info?.packageName ?: ""
        val inputType = info?.inputType ?: 0
        val imeOptions = info?.imeOptions ?: 0
        KrustBridge.syncEditorInfo(pkg, inputType, imeOptions)
        keyboardView?.reloadPreferences()
        keyboardView?.renderLayout()
        keyboardView?.refreshInsets()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardView?.cancelActiveTouches()
        super.onFinishInputView(finishingInput)
    }

    private fun handleRustCommand(action: Int, payload: Int): Boolean {
        val ic = currentInputConnection ?: return false
        return when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                val text = String(Character.toChars(payload))
                ic.commitText(text, 1)
                true
            }
            KrustBridge.ACTION_BACKSPACE -> deleteSingleCharBeforeCursor(ic)
            KrustBridge.ACTION_DELETE_WORD -> deleteWordBeforeCursor(ic)
            KrustBridge.ACTION_MOVE_CURSOR -> moveCursorClamped(ic, payload)
            KrustBridge.ACTION_ENTER -> {
                val resolvedAction = KrustBridge.getImeAction()
                if (resolvedAction != 0) {
                    ic.performEditorAction(resolvedAction)
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                true
            }
            else -> false
        }
    }

    private fun deleteSingleCharBeforeCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }
        val before = ic.getTextBeforeCursor(2, 0)
        if (before.isNullOrEmpty()) {
            return false
        }
        val deleteLen = if (before.length >= 2 && Character.isLowSurrogate(before[before.length - 1]) &&
            Character.isHighSurrogate(before[before.length - 2])
        ) {
            2
        } else {
            1
        }
        ic.deleteSurroundingText(deleteLen, 0)
        return true
    }

    private fun deleteWordBeforeCursor(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return true
        }

        val before = ic.getTextBeforeCursor(48, 0) ?: return false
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

        val beforeLen = ic.getTextBeforeCursor(512, 0)?.length ?: return false
        if (steps < 0) {
            val targetPos = (beforeLen + steps).coerceAtLeast(0)
            if (targetPos == beforeLen) return false
            ic.setSelection(targetPos, targetPos)
            return true
        } else {
            val afterLen = ic.getTextAfterCursor(steps + 4, 0)?.length ?: 0
            if (afterLen == 0) return false
            val targetPos = beforeLen + steps.coerceAtMost(afterLen)
            ic.setSelection(targetPos, targetPos)
            return true
        }
    }
}