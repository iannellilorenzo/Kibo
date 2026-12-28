package com.iannox.kibo.pictures

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.panels.ComingBack
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.wrapped
import java.io.ByteArrayOutputStream

// What the screens that work on the pictures of the clipboard have in common.

private const val SIDE_DP = 340

internal val Activity.isWide get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

/** [picture] has the whole height of a [wide][isWide] screen, with the rest beside it. */
internal fun Activity.pictureScreen(header: View, picture: View, controls: View): View = (if (isWide) row() else column()).apply {
    setBackgroundColor(uiColor(R.color.kb_background))
    padForSystemBarsAndKeyboard()
    if (isWide) {
        addView(picture, stretched(MATCH))
        addView(ScrollView(context).apply {
            addView(column {
                addView(header)
                addView(controls)
            })
        }, LinearLayout.LayoutParams(dp(SIDE_DP), MATCH))
    } else {
        addView(header)
        addView(picture, LinearLayout.LayoutParams(MATCH, 0, 1f))
        addView(controls)
    }
}

internal fun Activity.pictureHeader(title: Int, vararg buttons: View) = row {
    setPadding(dp(8), dp(8), dp(16), dp(4))
    addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { finish() })
    addView(textView(getString(title), 22f) {
        setPadding(dp(6), 0, dp(6), 0)
        layoutParams = stretched()
    })
    for (button in buttons) addView(button)
}

internal fun Activity.savePill(onClick: () -> Unit): TextView = accentPill(getString(R.string.retouch_save), onClick).apply {
    layoutParams = wrapped().apply { marginStart = dp(8) }
}

/** Puts the picture that [make] makes, null if it can not, among the clips, and goes back to them. */
internal fun Activity.keepPicture(make: () -> Bitmap?) {
    Thread {
        val isKept = try {
            val picture = make()
            picture != null && ByteArrayOutputStream().let {
                picture.compress(Bitmap.CompressFormat.PNG, 100, it)
                picture.recycle()
                ClipboardHistory.addPicture(this, it.toByteArray())
            }
        } catch (_: OutOfMemoryError) {
            false
        }
        runOnUiThread {
            if (!isKept) return@runOnUiThread giveUpPicture()
            ComingBack.to(Panel.CLIPBOARD)
            finish()
        }
    }.start()
}

internal fun Activity.giveUpPicture() {
    Toast.makeText(this, getString(R.string.photo_not_read), Toast.LENGTH_LONG).show()
    finish()
}
