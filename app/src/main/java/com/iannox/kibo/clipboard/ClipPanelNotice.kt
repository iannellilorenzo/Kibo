package com.iannox.kibo.clipboard

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.wrapped

/** At the bottom of the clipboard panel, over its list: a question, or what can still be undone. */
internal class ClipPanelNotice(private val host: PanelHost, private val look: ClipLook) {
    private val context = host.view.context
    private fun dp(value: Int) = context.dp(value)

    val view = FrameLayout(context).apply { visibility = View.GONE }

    fun hide() {
        view.removeAllViews()
        view.visibility = View.GONE
    }

    fun show(text: String, action: Int, onAction: () -> Unit, onDismiss: () -> Unit) {
        view.removeAllViews()
        view.visibility = View.VISIBLE
        view.addView(context.row {
            background = context.roundedBox(host.palette.popupBg, 14)
            elevation = dp(6).toFloat()
            setPadding(dp(14), dp(6), dp(6), dp(6))
            // A finger beside the buttons would open the clip below.
            isClickable = true
            addView(look.boldText(text, 13f).apply {
                gravity = Gravity.CENTER_VERTICAL
                shrinkToFit(maxSp = 13, lines = 2)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }, stretched(MATCH).apply { marginEnd = dp(8) })
            addView(look.button(context.getString(action), STYLE_ENTER, 13f, 14, onAction), wrapped(dp(34)))
            addView(look.icon(R.drawable.ic_set_close, R.string.dismiss, onDismiss), square(dp(34)))
        }, FrameLayout.LayoutParams(MATCH, dp(46)).apply { setMargins(dp(4), dp(4), dp(4), dp(6)) })
    }
}
