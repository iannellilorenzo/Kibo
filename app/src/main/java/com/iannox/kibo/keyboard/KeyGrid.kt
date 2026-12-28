package com.iannox.kibo.keyboard

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.ui.dp
import kotlin.math.hypot

/** The keys on show, by their place among them, and where each one sits in [root]. */
internal class KeyGrid(private val root: ViewGroup) {
    private val views = ArrayList<View>(50)
    private val specs = ArrayList<KeySpec>(50)
    private val tempRect = Rect()

    /** Where the letters were when the engine was last told, for the swipes recorded. */
    var letters: LetterCenters? = null
        private set

    fun clear() {
        views.clear()
        specs.clear()
    }

    fun add(view: View, spec: KeySpec) {
        views.add(view)
        specs.add(spec)
    }

    fun view(key: Int): View? = views.getOrNull(key)
    fun spec(key: Int): KeySpec? = specs.getOrNull(key)

    inline fun forEach(action: (View, KeySpec) -> Unit) {
        for (i in views.indices) action(views[i], specs[i])
    }

    /** Where [view], anywhere below [root], sits in its coordinates. Good until the next call. */
    fun boundsOf(view: View): Rect {
        tempRect.set(0, 0, view.width, view.height)
        root.offsetDescendantRectToMyCoords(view, tempRect)
        return tempRect
    }

    fun boundsOf(key: Int): Rect = boundsOf(views[key])

    /** The key at a point or, in the gaps, the nearest one; -1 when none is close. */
    fun keyAt(x: Float, y: Float): Int {
        val ix = x.toInt()
        val iy = y.toInt()
        for (i in views.indices) {
            if (boundsOf(i).contains(ix, iy)) return i
        }
        var bestIdx = -1
        var bestDist = root.dp(24).toFloat()
        for (i in views.indices) {
            val key = boundsOf(i)
            val dx = when {
                x < key.left -> key.left - x
                x > key.right -> x - key.right
                else -> 0f
            }
            val dy = when {
                y < key.top -> key.top - y
                y > key.bottom -> y - key.bottom
                else -> 0f
            }
            val dist = hypot(dx, dy)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return bestIdx
    }

    /** Tells the engine where each key is, for taps, and each letter, for swipes and typos. */
    fun syncToEngine() {
        val count = views.size
        if (count == 0) return
        val codes = IntArray(count) { specs[it].code }
        val bounds = FloatArray(count * 4)
        for (i in 0 until count) {
            val key = boundsOf(i)
            val b = i * 4
            bounds[b] = key.left.toFloat()
            bounds[b + 1] = key.top.toFloat()
            bounds[b + 2] = key.right.toFloat()
            bounds[b + 3] = key.bottom.toFloat()
        }
        KrustBridge.updateKeyMap(IntArray(count) { it }, codes, bounds)

        LetterCenters.of(codes, bounds, root.width, root.height)?.let {
            letters = it
            KrustBridge.safeUpdateKeyGeometry(it.chars, it.xs, it.ys)
        }
    }
}

/** The centre of each letter key, as fractions of the keyboard's width and height. */
internal class LetterCenters(val chars: String, val xs: FloatArray, val ys: FloatArray) {
    companion object {
        /** [bounds] holds the left, top, right and bottom of each key in [codes]. Null with no letters on show. */
        fun of(codes: IntArray, bounds: FloatArray, width: Int, height: Int): LetterCenters? {
            if (width <= 0 || height <= 0) return null
            val keys = codes.indices.filter { codes[it] > 0 && codes[it].toChar().isLetter() }
            if (keys.isEmpty()) return null
            fun center(key: Int, side: Int, size: Int) =
                ((bounds[key * 4 + side] + bounds[key * 4 + side + 2]) * 0.5f / size).coerceIn(0f, 1f)
            return LetterCenters(
                chars = String(CharArray(keys.size) { codes[keys[it]].toChar().lowercaseChar() }),
                xs = FloatArray(keys.size) { center(keys[it], 0, width) },
                ys = FloatArray(keys.size) { center(keys[it], 1, height) }
            )
        }
    }
}
