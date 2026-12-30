package com.iannox.kibo.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot

/**
 * What a finger on a card does: a tap, a hold, or, if they can be thrown away, a swipe to either side that does it. The
 * view follows the swipe, and comes back if it is let go too early. With a [drag], a held card can be carried elsewhere:
 * only a finger that lifts without moving asks what to do with it.
 */
internal class CardGestures(
    private val view: View,
    private val listener: Listener,
    private val drag: CardDrag<*>? = null,
    private val throws: Boolean = false
) : View.OnTouchListener {
    interface Listener {
        /** A finger is on the card, until [onReleased] or [onGone]. */
        fun onTouched() {}
        fun onReleased() {}
        fun onTap()
        /** Held long enough: it is asked what to do with it, or it can be carried. */
        fun onHeld()
        fun onAsked()
        /** False to have it come back. */
        fun onThrown(): Boolean = false
        /** The thrown card is out of sight. */
        fun onGone() {}
    }

    private enum class Gesture { PRESS, HOLD, CARRY, SCROLL, SWIPE }

    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var gesture = Gesture.PRESS

    private val hold = Runnable {
        gesture = Gesture.HOLD
        listener.onHeld()
        if (drag == null) {
            listener.onAsked()
        } else {
            view.isPressed = false
            view.parent?.requestDisallowInterceptTouchEvent(true)
            drag.lift(view, downX, downY)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        val dx = event.rawX - downX
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                gesture = Gesture.PRESS
                listener.onTouched()
                view.isPressed = true
                handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (isLifted) carry(event) else follow(dx, event.rawY - downY)
            MotionEvent.ACTION_UP -> {
                endPress()
                lift(dx)
            }
            MotionEvent.ACTION_CANCEL -> {
                endPress()
                if (isLifted) drag?.putDown()
                listener.onReleased()
                if (gesture == Gesture.SWIPE) comeBack(CANCEL_MS)
            }
            else -> return false
        }
        return true
    }

    private val isLifted get() = drag != null && (gesture == Gesture.HOLD || gesture == Gesture.CARRY)

    private fun carry(event: MotionEvent) {
        if (gesture == Gesture.HOLD && hypot(event.rawX - downX, event.rawY - downY) > slop) gesture = Gesture.CARRY
        if (gesture == Gesture.CARRY) drag?.carry(event.rawX, event.rawY)
    }

    private fun follow(dx: Float, dy: Float) {
        if (gesture != Gesture.SWIPE) {
            if (throws && abs(dx) > slop && abs(dx) > abs(dy) * 1.2f) {
                gesture = Gesture.SWIPE
                endPress()
                view.parent?.requestDisallowInterceptTouchEvent(true)
            } else if (abs(dy) > slop || !throws && abs(dx) > slop) {
                // A list too short to scroll never takes the gesture over, and lifting would tap.
                gesture = Gesture.SCROLL
                endPress()
            }
        }
        if (gesture == Gesture.SWIPE) {
            view.translationX = dx
            val progress = (abs(dx) / (view.width.coerceAtLeast(1) * 0.45f)).coerceIn(0f, 1f)
            view.alpha = 1f - progress * 0.7f
        }
    }

    private fun lift(dx: Float) {
        if (gesture == Gesture.SWIPE && abs(dx) >= view.width.coerceAtLeast(1) * 0.35f) {
            if (listener.onThrown()) return throwAway(toRight = dx > 0)
        }
        if (gesture == Gesture.CARRY && drag?.drop() == true) return
        if (isLifted) drag?.putDown()
        listener.onReleased()
        when (gesture) {
            Gesture.SWIPE -> comeBack(SWIPE_MS)
            Gesture.PRESS -> listener.onTap()
            Gesture.HOLD -> if (drag != null) listener.onAsked()
            Gesture.CARRY, Gesture.SCROLL -> {}
        }
    }

    private fun endPress() {
        handler.removeCallbacks(hold)
        view.isPressed = false
    }

    private fun throwAway(toRight: Boolean) {
        view.animate()
            .translationX(if (toRight) view.width.toFloat() else -view.width.toFloat())
            .alpha(0f)
            .setDuration(SWIPE_MS)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = listener.onGone()
            })
            .start()
    }

    private fun comeBack(durationMs: Long) {
        view.animate().translationX(0f).alpha(1f).setDuration(durationMs).start()
    }

    private companion object {
        const val SWIPE_MS = 140L
        const val CANCEL_MS = 120L
    }
}

/** Adds a [button] that is clicked with a tap and carried once held: nothing else is asked of it. */
@SuppressLint("ClickableViewAccessibility")
internal fun <T> CardDrag<T>.addButton(item: T, button: View) {
    add(item, button)
    button.setOnTouchListener(CardGestures(button, object : CardGestures.Listener {
        override fun onTap() {
            button.performClick()
        }
        override fun onHeld() {
            button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        override fun onAsked() {}
    }, this))
}
