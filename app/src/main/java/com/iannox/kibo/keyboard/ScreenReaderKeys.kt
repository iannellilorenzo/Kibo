package com.iannox.kibo.keyboard

import android.content.Context
import android.view.View
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R

/** What a screen reader can do with each key: everything a finger can. */
internal class ScreenReaderKeys(
    private val context: Context,
    private val keyboard: TouchedKeyboard,
    private val touches: () -> KeyTouches,
    /** Presses a key as a finger would, so it goes through everything a touch does. */
    private val tap: (View) -> Unit
) {
    fun accessibilityOf(key: View, code: Int) = KeyAccessibility(
        press = { tap(key) },
        choices = { keyboard.alternatesOf(code).map(::alternate) + toolsOn(code, held = false).map { KeyAccessibility.Choice(context.getString(it.title)) { run(it) } } },
        hold = when (code) {
            KrustBridge.KEY_SHIFT -> KeyAccessibility.Hold(R.string.lock_shift) { lockShift(key) }
            KrustBridge.KEY_TO_SYMBOLS -> KeyAccessibility.Hold(R.string.numpad, keyboard::openNumpad)
            KrustBridge.KEY_BACKSPACE -> KeyAccessibility.Hold(R.string.delete_word) { keyboard.perform(KrustBridge.ACTION_DELETE_WORD, 0) }
            else -> toolsOn(code, held = true).firstOrNull()?.let { KeyAccessibility.Hold(it.title) { run(it) } }
        }
    )

    private fun alternate(text: String): KeyAccessibility.Choice {
        val name = if (text == KeyTouches.EMOJI_OPENER) context.getString(R.string.emoji) else text
        return KeyAccessibility.Choice(name) { touches().writeAlternate(text) }
    }

    private fun run(tool: ToolbarTool) = keyboard.runGesture(tool.action, held = false)

    private fun toolsOn(code: Int, held: Boolean) =
        KeyGestures.assigned(context).filterKeys { it.code == code && it.isHold == held }.values
            // Nothing a screen reader could hold.
            .filter { it.action != KeyboardTool.TRACKPAD }

    /** Two quick taps lock Shift, after one more where a capital was already due: too fast to ask of a screen reader. */
    private fun lockShift(key: View) = repeat(3) {
        if (KrustBridge.getShiftState() != KrustBridge.SHIFT_CAPS) tap(key)
    }
}
