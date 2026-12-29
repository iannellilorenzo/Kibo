package com.iannox.kibo.settings

import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor

/** Opens and closes the [rows] under it, which few look for; closed, it says which they are. */
internal class MoreRow(context: Context, val rows: List<View>) : LinearLayout(context) {
    var isOpen = false
        private set

    private val names = context.textView(rows.mapNotNull(::nameOf).joinToString(", "), 13f) {
        alpha = 0.7f
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0)
    }
    private val arrow = ImageView(context).apply {
        setImageResource(R.drawable.ic_set_chevron)
        imageTintList = ColorStateList.valueOf(context.uiColor(R.color.key_enter_bg))
        scaleType = ImageView.ScaleType.CENTER
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        background = context.rippleBackground(14)
        setPadding(0, context.dp(6), 0, context.dp(6))
        addView(context.column {
            addView(context.textView(context.getString(R.string.more_options), 16f, MEDIUM_FONT, context.uiColor(R.color.key_enter_bg)))
            addView(names)
        }, stretched().apply { marginEnd = context.dp(12) })
        addView(arrow, square(context.dp(24)))
        setOnClickListener {
            isOpen = !isOpen
            show()
        }
        show()
    }

    private fun show() {
        for (row in rows) row.isVisible = isOpen
        names.isVisible = !isOpen
        arrow.rotation = if (isOpen) -90f else 90f
        stateDescription = context.getString(if (isOpen) R.string.more_options_open else R.string.more_options_closed)
    }

    private fun nameOf(view: View): String? = when (view) {
        is TextView -> view.text.toString()
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { nameOf(view.getChildAt(it)) }
        else -> null
    }
}
