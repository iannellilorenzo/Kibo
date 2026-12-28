package com.iannox.kibo.emoji

import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeProvider
import com.iannox.kibo.keyboard.KeyAccessibility
import com.iannox.kibo.words.LanguageSettings

/**
 * The emoji a screen reader finds in [grid], which draws them without a view each. Only those on
 * screen are listed: scrolling brings up the others, as in a list.
 */
internal class EmojiGridAccessibility(private val grid: EmojiGridView) : AccessibilityNodeProvider() {
    private val context = grid.context
    private var focused = NONE
    private var hovered = NONE

    override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
        if (id == HOST_VIEW_ID) {
            return AccessibilityNodeInfo.obtain(grid).also { info ->
                grid.onInitializeAccessibilityNodeInfo(info)
                for (cell in grid.visibleCells()) info.addChild(grid, cell)
            }
        }
        val forms = grid.formsAt(id) ?: return null
        val info = AccessibilityNodeInfo.obtain(grid, id)
        info.setParent(grid)
        info.packageName = context.packageName
        info.className = "android.widget.Button"
        info.contentDescription = nameOf(grid.toned(forms))
        val bounds = grid.cellBounds(id)
        val visible = Rect()
        info.isVisibleToUser = grid.getLocalVisibleRect(visible) && Rect.intersects(visible, bounds)
        val origin = IntArray(2).also(grid::getLocationOnScreen)
        info.setBoundsInScreen(Rect(bounds).apply { offset(origin[0], origin[1]) })
        info.isEnabled = true
        info.isClickable = true
        info.isFocusable = true
        info.isAccessibilityFocused = id == focused
        info.addAction(
            if (id == focused) AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS else AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS
        )
        info.addAction(AccessibilityAction.ACTION_CLICK)
        if (forms.size > 1) {
            forms.forEachIndexed { i, form -> info.addAction(AccessibilityAction(KeyAccessibility.FIRST_CHOICE + i, nameOf(form))) }
        }
        return info
    }

    override fun performAction(id: Int, action: Int, args: Bundle?): Boolean {
        if (id == HOST_VIEW_ID) return grid.performAccessibilityAction(action, args)
        val forms = grid.formsAt(id) ?: return false
        when (action) {
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                if (id == focused) return false
                focused = id
                grid.requestRectangleOnScreen(grid.cellBounds(id))
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
            }
            AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                if (id != focused) return false
                focused = NONE
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
            }
            AccessibilityNodeInfo.ACTION_CLICK -> {
                grid.onPick?.invoke(grid.toned(forms))
                send(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
            }
            else -> {
                val form = forms.getOrNull(action - KeyAccessibility.FIRST_CHOICE) ?: return false
                grid.onPickForm?.invoke(forms, form)
                send(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
            }
        }
        return true
    }

    override fun findFocus(focus: Int): AccessibilityNodeInfo? =
        if (focus == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY && focused != NONE) createAccessibilityNodeInfo(focused) else null

    /** The finger exploring the screen moved over the grid: true while it is on an emoji. */
    fun onHover(event: MotionEvent): Boolean {
        val over = if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) NONE else grid.cellAt(event.x, event.y) ?: NONE
        if (over != hovered) {
            val left = hovered
            hovered = over
            if (over != NONE) send(over, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
            if (left != NONE) send(left, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
        }
        return over != NONE
    }

    private fun nameOf(emoji: String): String =
        EmojiData.nameOf(context, LanguageSettings.getActiveLanguage(context), emoji) ?: emoji

    private fun send(id: Int, type: Int) {
        val event = AccessibilityEvent.obtain(type)
        event.setSource(grid, id)
        event.packageName = context.packageName
        grid.parent?.requestSendAccessibilityEvent(grid, event)
    }

    private companion object {
        const val NONE = Int.MIN_VALUE
    }
}
