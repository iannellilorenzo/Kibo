package com.iannox.kibo.settings

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.uiColor

internal const val ICONS_PER_ROW = 4

/** Every [AppIcon] to choose from, in the shape this phone gives them. */
internal fun SettingsActivity.createAppIconSection(): View {
    val current = AppIcon.current(this).offered
    changeables.add(
        "app_icon", "PREFERENCES", getString(R.string.app_icon), AppIcon.DEFAULT,
        get = { AppIcon.current(this).offered }, show = { it.label }, pick = { it.use(this) }
    )
    val images = AppIcon.choices.map { ImageView(this) }
    inBackground({ AppIcon.choices.map { getDrawable(it.image) } }) { drawn ->
        drawn?.zip(images)?.forEach { (drawable, image) -> image.setImageDrawable(drawable) }
    }
    val cells = AppIcon.choices.zip(images) { icon, image ->
        iconCell(image, isPicked = icon == current) { icon.use(this) }.apply {
            addView(textView(icon.label, 12f) {
                gravity = Gravity.CENTER
                shrinkToFit()
                setPadding(0, dp(4), 0, 0)
            })
        }
    }
    return titledSection(R.string.app_icon, R.string.app_icon_desc, *evenRows(cells, ICONS_PER_ROW, heightDp = 88).toTypedArray())
}

/** Behind the one of several pictures that is in use. */
internal fun Context.pickedBox(radiusDp: Int = 16) = roundedBox(uiColor(R.color.key_action_bg), radiusDp).apply { setStroke(dp(2), uiColor(R.color.key_enter_bg)) }

internal fun SettingsActivity.iconCell(image: View, isPicked: Boolean, onClick: () -> Unit) = column {
    gravity = Gravity.CENTER
    setPadding(dp(4), dp(4), dp(4), dp(4))
    isSelected = isPicked
    background = if (isPicked) pickedBox() else rippleBackground(16)
    addView(image, square(dp(52)))
    setOnClickListener { if (!isPicked) onClick() }
}
