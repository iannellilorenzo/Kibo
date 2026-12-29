package com.iannox.kibo.clipboard

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.TextView
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.textButton
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.wrapped

/** What the clipboard panel is built of. */
internal class ClipLook(private val host: PanelHost) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    /** The panel's flat bold buttons; Enter-styled ones take the Enter key's text color. */
    fun button(label: String, style: Int, textSp: Float, padDp: Int, onClick: () -> Unit) =
        context.textButton(label, textSp, onClick = onClick).apply {
            setFittingTextSize(textSp)
            setTextColor(if (style == STYLE_ENTER) palette.keyEnterText else palette.keyText)
            background = host.keyBackground(style)
            setPadding(dp(padDp), 0, dp(padDp), 0)
            // Android's smallest button would take the room of others.
            minWidth = 0
            minimumWidth = 0
        }

    fun cardButton(label: String, style: Int = STYLE_ACTION, onClick: () -> Unit) =
        button(label, style, 11.5f, 8, onClick).apply { shrinkToFit(maxSp = 12) }

    fun boldText(text: String, sizeSp: Float) = context.textView(text, sizeSp, Typeface.DEFAULT_BOLD, palette.keyText)

    fun icon(icon: Int, name: Int, onClick: () -> Unit) =
        context.panelIcon(icon, name, palette.barText).apply { onTap(host, onClick) }

    fun folderName(name: String, dot: Int?): TextView = context.textView(name, 13f, color = palette.keyText) {
        setFittingTextSize(13f)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(12), 0, dp(12), 0)
        if (dot == null) return@textView
        setCompoundDrawablesRelative(oval(dot).apply { setBounds(0, 0, dp(10), dp(10)) }, null, null, null)
        compoundDrawablePadding = dp(6)
    }

    /** Something to do with clips: its [icon] over its [name], dimmed while there is nothing to do it to. */
    fun tool(icon: Int, name: Int, enabled: Boolean = true, onClick: () -> Unit) = context.column {
        gravity = Gravity.CENTER
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(palette.keyText)
        }, square(dp(20)))
        addView(context.textView(context.getString(name), 10.5f, color = palette.keyText) {
            gravity = Gravity.CENTER
            shrinkToFit(maxSp = 11)
        }, fullWidth(dp(16)))
        background = host.keyBackground(STYLE_ACTION)
        setPadding(dp(2), 0, dp(2), 0)
        contentDescription = context.getString(name)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        if (enabled) onTap(host, onClick)
    }

    /** Things side by side, as many as there are: they scroll. */
    fun strip(things: List<View>) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(context.row { for (thing in things) addView(thing, wrapped(MATCH).apply { marginEnd = dp(6) }) })
    }

    /** A part of a clip, or one found by the search. */
    fun piece(text: String, fill: Int): TextView = context.textView(text, 14f, color = palette.keyText) {
        setFittingTextSize(14f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = context.roundedBox(fill, 12)
    }
}
