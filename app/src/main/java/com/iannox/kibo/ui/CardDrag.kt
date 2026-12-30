package com.iannox.kibo.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.iannox.kibo.R
import kotlin.math.roundToInt

/**
 * Puts cards in another order: the held one follows the finger over the rows of [list], or along [list] itself if it holds
 * them [across], and the others make room for it. Nothing changes until it is let go, when [onMoved] is told what the
 * cards are, in their new order. Screen readers move them by actions on the card.
 */
internal class CardDrag<T>(
    private val list: LinearLayout,
    private val across: Boolean = false,
    private val onMoved: (List<T>) -> Unit
) {
    private val items = ArrayList<T>()
    private val cards = ArrayList<View>()
    /** Where the middle of each card is in [list], as long as none moves. */
    private var places = emptyList<Pair<Float, Float>>()
    private var from = -1
    private var to = -1
    private var startX = 0f
    private var startY = 0f
    private var fingerX = 0f
    private var fingerY = 0f
    private var startScrollX = 0
    private var startScrollY = 0
    private var carried = false
    private val pageAt = IntArray(2)
    /** What scrolls the [list]. */
    private val page get() = list.parent as? FrameLayout

    private val scrolling = object : Runnable {
        override fun run() {
            val page = page ?: return
            if (from == -1) return
            page.getLocationOnScreen(pageAt)
            val edge = list.context.dp(EDGE_DP).toFloat()
            val speed = if (across) DragReorder.edgeSpeed(fingerX - pageAt[0], page.width.toFloat(), edge)
            else DragReorder.edgeSpeed(fingerY - pageAt[1], page.height.toFloat(), edge)
            if (speed != 0f) {
                val by = (speed * list.context.dp(SCROLL_DP)).roundToInt()
                page.scrollBy(if (across) by else 0, if (across) 0 else by)
                follow()
            }
            list.postOnAnimation(this)
        }
    }

    /** In the order they are shown in. */
    fun add(item: T, card: View) {
        items += item
        cards += card
        card.accessibilityDelegate = MoveActions(item)
    }

    fun lift(card: View, x: Float, y: Float) {
        from = cards.indexOf(card)
        if (from == -1) return
        to = from
        startX = x
        startY = y
        startScrollX = page?.scrollX ?: 0
        startScrollY = page?.scrollY ?: 0
        places = cards.map { (leftOf(it) + it.width / 2f) to (topOf(it) + it.height / 2f) }
        // It leaves its row, and goes over the ones below and past the last.
        page?.clipChildren = false
        list.clipChildren = false
        rowOf(card).clipChildren = false
        rowOf(card).clipToPadding = false
        raise(card, dp = 8)
        card.animate().scaleX(LIFTED).scaleY(LIFTED).setDuration(MOVE_MS).start()
    }

    fun carry(x: Float, y: Float) {
        if (from == -1) return
        fingerX = x
        fingerY = y
        follow()
        if (!carried) list.postOnAnimation(scrolling)
        carried = true
    }

    private fun follow() {
        val card = cards[from]
        card.translationX = fingerX - startX + (page?.scrollX ?: 0) - startScrollX
        if (!across) card.translationY = fingerY - startY + (page?.scrollY ?: 0) - startScrollY
        val target = nearest(places[from].first + card.translationX, places[from].second + card.translationY, places)
        if (target == to) return
        to = target
        for ((place, i) in moved(cards.indices.toList(), from, to).withIndex()) if (i != from) {
            val (x, y) = if (across) asideBy(i) to 0f else places[place].first - places[i].first to places[place].second - places[i].second
            cards[i].animate().translationX(x).translationY(y).setDuration(MOVE_MS).start()
        }
    }

    /** Side by side, cards are as wide as what they say: the others move by the room the dragged one takes. */
    private fun asideBy(place: Int): Float {
        val room = cards[from].let { it.width + (it.layoutParams as ViewGroup.MarginLayoutParams).marginEnd }.toFloat()
        return when (place) {
            in from + 1..to -> -room
            in to until from -> room
            else -> 0f
        }
    }

    /** True if that puts the cards in another order. */
    fun drop(): Boolean {
        if (from == -1) return false
        val changes = to != from
        if (changes) onMoved(moved(items, from, to))
        putDown()
        return changes
    }

    /** All go back where they were. */
    fun putDown() {
        if (from == -1) return
        val card = cards[from]
        from = -1
        carried = false
        list.removeCallbacks(scrolling)
        for (one in cards) one.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(MOVE_MS).start()
        raise(card, dp = 0)
    }

    private fun rowOf(card: View) = card.parent as ViewGroup
    private fun leftOf(card: View) = card.left + if (across) 0 else rowOf(card).left
    private fun topOf(card: View) = card.top + if (across) 0 else rowOf(card).top

    private fun raise(card: View, dp: Int) {
        card.translationZ = list.context.dp(dp).toFloat()
        rowOf(card).translationZ = card.translationZ
    }

    private inner class MoveActions(private val item: T) : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            val at = items.indexOf(item)
            if (at > 0) info.addAction(AccessibilityAction(R.id.action_move_up, list.context.getString(R.string.move_up)))
            if (at < items.lastIndex) info.addAction(AccessibilityAction(R.id.action_move_down, list.context.getString(R.string.move_down)))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
            val by = when (action) {
                R.id.action_move_up -> -1
                R.id.action_move_down -> 1
                else -> return super.performAccessibilityAction(host, action, args)
            }
            val at = items.indexOf(item)
            if (at + by !in items.indices) return false
            onMoved(moved(items, at, at + by))
            return true
        }
    }

    companion object {
        private const val EDGE_DP = 40
        /** At most, in a frame. */
        private const val SCROLL_DP = 8
        private const val MOVE_MS = 120L
        private const val LIFTED = 1.05f

        fun <T> moved(all: List<T>, from: Int, to: Int): List<T> = all.toMutableList().apply { add(to, removeAt(from)) }

        fun nearest(x: Float, y: Float, places: List<Pair<Float, Float>>): Int = places.indices.minBy {
            val (placeX, placeY) = places[it]
            (placeX - x) * (placeX - x) + (placeY - y) * (placeY - y)
        }
    }
}
