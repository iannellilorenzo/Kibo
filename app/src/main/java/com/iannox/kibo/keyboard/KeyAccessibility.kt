package com.iannox.kibo.keyboard

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction

/**
 * Lets a screen reader type with one key. The keyboard reads touches itself, over views that do
 * nothing on their own: here they become text entry keys, which type as the finger exploring them
 * lifts, with what a long press offers ([choices], or what [hold] does) among their actions.
 */
internal class KeyAccessibility(
    private val press: () -> Unit,
    private val choices: () -> List<Choice>,
    private val hold: Hold?
) : View.AccessibilityDelegate() {
    class Choice(val name: String, val write: () -> Unit)
    class Hold(val name: Int, val run: () -> Unit)

    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.isTextEntryKey = true
        info.isClickable = true
        info.addAction(AccessibilityAction.ACTION_CLICK)
        if (hold != null) {
            info.isLongClickable = true
            info.addAction(AccessibilityAction(AccessibilityAction.ACTION_LONG_CLICK.id, host.context.getString(hold.name)))
        }
        choices().forEachIndexed { i, choice -> info.addAction(AccessibilityAction(FIRST_CHOICE + i, choice.name)) }
    }

    override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> press()
            AccessibilityNodeInfo.ACTION_LONG_CLICK -> (hold ?: return false).run()
            else -> {
                if (action < FIRST_CHOICE) return super.performAccessibilityAction(host, action, args)
                (choices().getOrNull(action - FIRST_CHOICE) ?: return false).write()
            }
        }
        host.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
        return true
    }

    companion object {
        /** Actions made up as they are needed, above every resource id and Android's own actions. */
        const val FIRST_CHOICE = 0x7F7F0000 + 1
    }
}
