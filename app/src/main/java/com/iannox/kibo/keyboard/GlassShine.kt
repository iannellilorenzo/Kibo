package com.iannox.kibo.keyboard

import android.view.View
import com.iannox.kibo.themes.ThemeMotion
import com.iannox.kibo.themes.TiltSensor
import com.iannox.kibo.ui.GlassLight
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.relight
import kotlin.math.abs

/** Has the light on the glass of the [keyboard] go around as the phone leans, as a real one would. */
internal class GlassShine(private val keyboard: View) {
    private val tilt = TiltSensor(keyboard.context, ::follow)

    /** Starts or stops it, as the settings and the battery now want, for keys of this [style] that [are seen][isSeen] or not. */
    fun update(style: UiStyle, isSeen: Boolean) {
        val context = keyboard.context
        if (isSeen && style == UiStyle.GLASS && KeyboardSettings.KEY_LIGHT_TILTS.get(context) && ThemeMotion.canMove(context)) return tilt.start()
        tilt.stop()
        turnTo(0f)
    }

    private fun follow() {
        turnTo(tilt.x * SIDE_TURN + tilt.y * FRONT_TURN)
    }

    private fun turnTo(turn: Float) {
        // All keys are drawn again each time: not for what is hard to see.
        if (abs(turn - GlassLight.turn) < SEEN) return
        GlassLight.turn = turn
        keyboard.relight()
    }

    private companion object {
        /** Degrees, for a phone that leans all the way. */
        const val SIDE_TURN = 90f
        const val FRONT_TURN = 40f
        const val SEEN = 3f
    }
}
