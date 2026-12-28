package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.graphics.Rect
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.animation.AnimationUtils
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import kotlin.math.roundToInt

/**
 * Reorders the rows of [list] as one is dragged by its handle, scrolling [page] while the finger
 * is near its top or bottom. The row follows the finger and the others slide aside; the list
 * itself is reordered once, on release, because removing the touched row mid-drag makes Android
 * cancel the gesture. Screen readers get "move up" and "move down" actions on the handle instead.
 */
internal class DragReorder(
    private val list: LinearLayout,
    private val page: () -> ScrollView?,
    private val onLifted: (row: View, lifted: Boolean) -> Unit,
    private val onMoved: (from: Int, to: Int) -> Unit
) {
    private var row: View? = null
    private var from = -1
    private var to = -1
    private var fingerY = 0f
    private var startFingerY = 0f
    private var startScrollY = 0
    private var scrolling = false
    private var lastFrameMs = 0L
    private val pageLocation = IntArray(2)
    private val handles = HashMap<View, View>()

    @SuppressLint("ClickableViewAccessibility")
    fun attach(handle: View, row: View) {
        handles[row] = handle
        handle.accessibilityDelegate = MoveActions(row)
        handle.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // A second finger on another handle leaves the drag under way alone.
                    if (this.row != null) return@setOnTouchListener false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    lift(row, event.rawY)
                }
                MotionEvent.ACTION_MOVE -> {
                    fingerY = event.rawY
                    follow()
                    startScrolling()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> list.post(::drop)
            }
            true
        }
    }

    /** Says where each row stands on its handle; to be called once the rows are in the list. */
    fun describePlaces() {
        for (i in 0 until list.childCount) {
            handles[list.getChildAt(i)]?.stateDescription =
                list.context.getString(R.string.place_in_list, i + 1, list.childCount)
        }
    }

    private inner class MoveActions(private val row: View) : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (!host.isEnabled) return
            val at = list.indexOfChild(row)
            val context = list.context
            if (at > 0) info.addAction(AccessibilityAction(R.id.action_move_up, context.getString(R.string.move_up)))
            if (at < list.childCount - 1) {
                info.addAction(AccessibilityAction(R.id.action_move_down, context.getString(R.string.move_down)))
            }
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
            R.id.action_move_up -> host.isEnabled && step(row, -1)
            R.id.action_move_down -> host.isEnabled && step(row, 1)
            else -> super.performAccessibilityAction(host, action, args)
        }
    }

    private fun step(moved: View, by: Int): Boolean {
        val at = list.indexOfChild(moved)
        val neighbour = list.getChildAt(at + by)
        if (row != null || neighbour == null) return false
        // The neighbour changes sides: a row taken out of the list would lose the reader's focus.
        list.removeView(neighbour)
        list.addView(neighbour, at)
        onMoved(at, at + by)
        describePlaces()
        list.post { moved.requestRectangleOnScreen(Rect(0, 0, moved.width, moved.height)) }
        return true
    }

    private fun lift(lifted: View, y: Float) {
        row = lifted
        from = list.indexOfChild(lifted)
        to = from
        fingerY = y
        startFingerY = y
        startScrollY = page()?.scrollY ?: 0
        onLifted(lifted, true)
        lifted.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** How far the finger took the row from its place, through the page's scrolling too. */
    private fun draggedBy(): Float = fingerY - startFingerY + ((page()?.scrollY ?: 0) - startScrollY)

    private fun highest(row: View) = (list.getChildAt(0).top - row.top).toFloat()
    private fun lowest(row: View) = (list.getChildAt(list.childCount - 1).top - row.top).toFloat()

    private fun follow() {
        val row = row ?: return
        row.translationY = draggedBy().coerceIn(highest(row), lowest(row))
        // Rows trade places once half covered: the dragged one stops level with the first and the
        // last, so its center never gets past theirs.
        val top = row.top + row.translationY
        var target = from
        for (i in 0 until list.childCount) {
            val other = list.getChildAt(i)
            val otherCenter = other.top + other.height / 2f
            if (i < from && top < otherCenter) target = minOf(target, i)
            if (i > from && top + row.height > otherCenter) target = maxOf(target, i)
        }
        if (target == to) return
        to = target
        val slot = (row.height + (row.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin).toFloat()
        for (i in 0 until list.childCount) {
            if (i == from) continue
            list.getChildAt(i).translationY = when (i) {
                in from + 1..to -> -slot
                in to until from -> slot
                else -> 0f
            }
        }
        row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun startScrolling() {
        if (scrolling || scrollSpeed() == 0f) return
        scrolling = true
        lastFrameMs = AnimationUtils.currentAnimationTimeMillis()
        list.postOnAnimation(::scrollFrame)
    }

    private fun scrollFrame() {
        val page = page()
        val speed = scrollSpeed()
        scrolling = page != null && speed != 0f
        if (page == null || !scrolling) return
        val now = AnimationUtils.currentAnimationTimeMillis()
        page.scrollBy(0, (speed * list.context.dp(SCROLL_DP_PER_S) * (now - lastFrameMs) / 1000f).roundToInt())
        lastFrameMs = now
        follow()
        list.postOnAnimation(::scrollFrame)
    }

    /** From -1, full speed up, to 1; 0 away from the edges and once the row has nowhere to go. */
    private fun scrollSpeed(): Float {
        val row = row ?: return 0f
        val page = page() ?: return 0f
        page.getLocationOnScreen(pageLocation)
        val top = pageLocation[1]
        val speed = edgeSpeed(fingerY - top, page.height.toFloat(), list.context.dp(EDGE_DP).toFloat())
        val by = draggedBy()
        return if ((speed < 0 && by <= highest(row)) || (speed > 0 && by >= lowest(row))) 0f else speed
    }

    private fun drop() {
        val dropped = row ?: return
        row = null
        for (i in 0 until list.childCount) list.getChildAt(i).translationY = 0f
        onLifted(dropped, false)
        if (to == from) return
        list.removeView(dropped)
        list.addView(dropped, to)
        onMoved(from, to)
        describePlaces()
    }

    companion object {
        private const val EDGE_DP = 72
        private const val SCROLL_DP_PER_S = 700

        /** Rises from 0 at [edge] inside a page [height] tall to 1 at its border, negative at the top. */
        fun edgeSpeed(y: Float, height: Float, edge: Float): Float = when {
            y < edge -> -((edge - y) / edge).coerceAtMost(1f)
            y > height - edge -> ((y - height + edge) / edge).coerceAtMost(1f)
            else -> 0f
        }
    }
}
