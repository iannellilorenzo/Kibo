package com.iannox.kibo

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo

class KiboImeService : InputMethodService() {

    private var keyboardView: KeyboardView? = null

    override fun onCreateInputView(): View {
        val kb = KeyboardView(this) { action, codepoint ->
            handleRustCommand(action, codepoint)
        }

        val baseBottomPad = kb.paddingBottom
        kb.setOnApplyWindowInsetsListener { v, insets ->
            val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, baseBottomPad + navBottom)
            insets
        }

        keyboardView = kb
        return kb
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val inputType = info?.inputType ?: 0
        val imeOptions = info?.imeOptions ?: 0
        KrustBridge.syncEditorInfo(inputType, imeOptions)
        keyboardView?.renderLayout()
    }

    private fun handleRustCommand(action: Int, codepoint: Int) {
        val ic = currentInputConnection ?: return
        when (action) {
            KrustBridge.ACTION_COMMIT_CHAR -> {
                val text = String(Character.toChars(codepoint))
                ic.commitText(text, 1)
            }
            KrustBridge.ACTION_BACKSPACE -> {
                val selected = ic.getSelectedText(0)
                if (selected.isNullOrEmpty()) {
                    ic.deleteSurroundingText(1, 0)
                } else {
                    ic.commitText("", 1)
                }
            }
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
            }
        }
    }
}