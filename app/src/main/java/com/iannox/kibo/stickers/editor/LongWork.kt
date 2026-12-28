package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.app.AlertDialog
import com.iannox.kibo.R
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.showStyled
import java.io.IOException

/** What takes a while, one at a time: a dialog tells how far it is, and can give it up. */
internal class LongWork(private val activity: Activity, private val onEnd: () -> Unit) {
    /** On show while something is being done: it is given up once this is another one. */
    @Volatile
    private var shown: AlertDialog? = null

    val isUnderWay get() = shown != null

    /** [work] tells how much of it is done, and stops there once given up. [done] gets null if it failed. */
    fun <T> start(title: Int, onCancel: () -> Unit = {}, work: (tell: (Float) -> Unit) -> T?, done: (T?) -> Unit) {
        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(title))
            .setMessage(activity.getString(R.string.percent, 0))
            .setNegativeButton(activity.getString(R.string.cancel)) { _, _ ->
                end()
                onCancel()
            }
            .setCancelable(false)
            .showStyled()
        shown = dialog
        activity.inBackground({ work { tell(dialog, it) } }) { made ->
            if (shown !== dialog) return@inBackground
            end()
            done(made)
        }
    }

    private fun tell(dialog: AlertDialog, done: Float) {
        if (shown !== dialog) throw IOException("Cancelled")
        activity.runOnUiThread { dialog.setMessage(activity.getString(R.string.percent, (done * 100).toInt())) }
    }

    private fun end() {
        giveUp()
        onEnd()
    }

    fun giveUp() {
        shown?.dismiss()
        shown = null
    }
}
