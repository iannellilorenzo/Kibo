package com.iannox.kibo

import android.inputmethodservice.InputMethodService
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

class KiboImeService : InputMethodService() {

    override fun onCreateInputView(): View {
        val rustReady = KrustBridge.shouldReturnToMainLayout('\''.code)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(24, 32, 24, 32)
            addView(Button(context).apply {
                text = if (rustReady) "Kibo + Krust OK (tap to write)" else "JNI Error"
                setOnClickListener {
                    currentInputConnection?.commitText("kibo ", 1)
                }
            })
        }
    }
}