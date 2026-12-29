package com.iannox.kibo.clipboard

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.ui.DragReorder
import com.iannox.kibo.ui.dp
import kotlin.math.roundToInt

/**
 * Puts the pinned clips of the panel in another order: the held card follows the finger over the
 * rows of [list], and the others make room for it. Nothing changes until it is let go, when
 * [onMoved] is told the clips in their new order. Screen readers move them by actions on the card.
 */
internal class ClipDrag(private val list: LinearLayout, private val onMoved: (clips: List<Long>) -> Unit) {
    private val clips = ArrayList<Long>()
    private val cards = ArrayList<View>()
    /** Where the middle of each card is in [list], as long as none moves. */
    private var places = emptyList<Pair<Float, Float>>()
    private var from = -1
    private var to = -1
    private var startX = 0f
    private var startY = 0f
    private var fingerX = 0f
    private var fingerY = 0f
    private var startScroll = 0
    private var carried = false
    private val pageAt = IntArray(2)
    private val page get() = list.parent as? ScrollView

    private val scrolling = object : Runnable {
        override fun run() {
            val page = page ?: return
            if (from == -1) return
            page.getLocationOnScreen(pageAt)
            val speed = DragReorder.edgeSpeed(fingerY - pageAt[1], page.height.toFloat(), list.context.dp(EDGE_DP).toFloat())
            if (speed != 0f) {
                page.scrollBy(0, (speed * list.context.dp(SCROLL_DP)).roundToInt())
                follow()
            }
            list.postOnAnimation(this)
        }
    }

    /** In the order they are shown in. */
    fun add(clip: Long, card: View) {
        clips += clip
        cards += card
        card.accessibilityDelegate = MoveActions(clip)
    }

    fun lift(card: View, x: Float, y: Float) {
        from = cards.indexOf(card)
        if (from == -1) return
        to = from
        startX = x
        startY = y
        startScroll = page?.scrollY ?: 0
        places = cards.map { (rowOf(it).left + it.left + it.width / 2f) to (rowOf(it).top + it.top + it.height / 2f) }
        // It leaves its row, and goes over the ones below and past the last.
        page?.clipChildren = false
        list.clipChildren = false
        rowOf(card).clipChildren = false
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
        card.translationX = fingerX - startX
        card.translationY = fingerY - startY + (page?.scrollY ?: 0) - startScroll
        val target = nearest(places[from].first + card.translationX, places[from].second + card.translationY, places)
        if (target == to) return
        to = target
        for ((place, i) in moved(cards.indices.toList(), from, to).withIndex()) if (i != from) cards[i].animate()
            .translationX(places[place].first - places[i].first)
            .translationY(places[place].second - places[i].second)
            .setDuration(MOVE_MS).start()
    }

    /** True if that puts the clips in another order. */
    fun drop(): Boolean {
        if (from == -1) return false
        val changes = to != from
        if (changes) onMoved(moved(clips, from, to))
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

    private fun raise(card: View, dp: Int) {
        card.translationZ = list.context.dp(dp).toFloat()
        rowOf(card).translationZ = card.translationZ
    }

    private inner class MoveActions(private val clip: Long) : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            val at = clips.indexOf(clip)
            if (at > 0) info.addAction(AccessibilityAction(R.id.action_move_up, list.context.getString(R.string.move_up)))
            if (at < clips.lastIndex) info.addAction(AccessibilityAction(R.id.action_move_down, list.context.getString(R.string.move_down)))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
            val by = when (action) {
                R.id.action_move_up -> -1
                R.id.action_move_down -> 1
                else -> return super.performAccessibilityAction(host, action, args)
            }
            val at = clips.indexOf(clip)
            if (at + by !in clips.indices) return false
            onMoved(moved(clips, at, at + by))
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
