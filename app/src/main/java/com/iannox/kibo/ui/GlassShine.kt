package com.iannox.kibo.ui

import android.view.View
import com.iannox.kibo.prefs.BoolSetting
import com.iannox.kibo.themes.ThemeMotion
import com.iannox.kibo.themes.TiltSensor
import kotlin.math.abs

/** The light that all glass shines in, which goes around as the phone leans, as a real one would. */
internal object GlassShine {
    private var turn = 0f

    /** How many degrees it has gone from its place at the top left, for what is drawn in the window of [view]: each has a switch of its own. */
    fun turnOver(view: View?): Float {
        if (turn == 0f || view == null) return 0f
        val window = view.rootView
        return if (lit.any { it.rootView === window }) turn else 0f
    }

    /** What is on show in it: the keyboard, a screen of Kibo's or both, which one sensor does for. */
    private val lit = LinkedHashSet<View>()
    private var tilt: TiltSensor? = null

    /** Has it move or not over all there is in [view], as the [setting] and the battery now want, while it [is seen][isSeen]. */
    fun update(view: View, style: UiStyle, setting: BoolSetting, isSeen: Boolean) {
        val context = view.context
        val isLit = isSeen && style == UiStyle.GLASS && setting.get(context) && ThemeMotion.canMove(context)
        val hasChanged = if (isLit) lit.add(view) else lit.remove(view)
        if (!hasChanged) return
        val sensor = tilt ?: TiltSensor(context.applicationContext, ::follow).also { tilt = it }
        if (lit.isNotEmpty()) {
            sensor.start()
        } else {
            sensor.stop()
            turn = 0f
        }
        // It may have moved since this was drawn.
        view.relight()
    }

    private fun follow() {
        val tilt = tilt ?: return
        val now = tilt.x * SIDE_TURN + tilt.y * FRONT_TURN
        // All of the glass is drawn again each time: not for what is hard to see.
        if (abs(now - turn) < SEEN) return
        turn = now
        lit.forEach(View::relight)
    }

    /** Degrees, for a phone that leans all the way. */
    private const val SIDE_TURN = 90f
    private const val FRONT_TURN = 40f
    private const val SEEN = 3f
}
