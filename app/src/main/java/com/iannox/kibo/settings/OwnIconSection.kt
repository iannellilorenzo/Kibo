package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.REQ_OWN_ICON
import com.iannox.kibo.ui.CardDrag
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.addButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection

/** The icons the user made, to pass from one to another with a tap, and what makes them. */
internal class OwnIconSection(private val activity: SettingsActivity) {
    private val content = activity.column()
    val view: View = activity.titledSection(R.string.own_icon, R.string.own_icon_desc, content, topDp = 0)

    init {
        refresh()
    }

    fun refresh(): Unit = with(activity) {
        content.removeAllViews()
        val icons = OwnIcon.all(this)
        if (icons.isEmpty()) {
            content.addView(actionButton(getString(R.string.own_icon_pick), accent = false, onClick = { make() }))
            return
        }
        val current = OwnIcon.current(this)
        val images = icons.map { ImageView(this) }
        inBackground({ icons.map { OwnIcon.drawable(this, it) } }) { drawn ->
            drawn?.zip(images)?.forEach { (drawable, image) -> image.setImageDrawable(drawable) }
        }
        val drag = CardDrag<Long>(content) { order ->
            ScreenSettings.setOwnIconOrder(this, order)
            // Posted: the icon let go still has to see its finger leave.
            content.post(::refresh)
        }
        val cells = icons.mapIndexed { i, icon ->
            iconCell(images[i], isPicked = icon == current) { use(icon) }.apply {
                contentDescription = getString(R.string.own_icon_number, i + 1)
                drag.addButton(icon, this)
            }
        }
        val add = iconCell(textView("+", 28f) { gravity = Gravity.CENTER }, isPicked = false, onClick = { make() }).apply {
            contentDescription = getString(R.string.own_icon_pick)
        }
        evenRows(cells + add, ICONS_PER_ROW, heightDp = 64).forEach(content::addView)
        if (current == null) return
        content.addView(actionButton(getString(R.string.own_icon_to_home), accent = false) {
            if (!OwnIcon.putOnHome(this)) showNotice(getString(R.string.own_icon_no_home), NoticeTone.ERROR)
        })
        content.addView(row {
            addView(smallButton(getString(R.string.own_icon_edit)) { make(current) })
            addView(smallButton(getString(R.string.own_icon_duplicate)) { duplicate(current) }.margins { marginStart = dp(8) })
        })
        content.addView(row {
            setPadding(0, dp(8), 0, 0)
            addView(smallButton(getString(R.string.own_icon_stop)) { use(null) })
            addView(smallButton(getString(R.string.delete)) { confirmDelete(current) }.margins { marginStart = dp(8) })
        })
    }

    /** A new one, or again [icon]. */
    private fun make(icon: Long? = null) {
        @Suppress("DEPRECATION")
        activity.startActivityForResult(Intent(activity, OwnIconActivity::class.java).putExtra(OwnIconActivity.EXTRA_ICON, icon ?: 0L), REQ_OWN_ICON)
    }

    private fun use(icon: Long?) {
        OwnIcon.use(activity, icon)
        activity.showOwnIcon()
    }

    private fun duplicate(icon: Long) = with(activity) {
        inBackground({ OwnIcon.duplicate(this, icon) }) { made ->
            if (made == null) showNotice(getString(R.string.file_not_written), NoticeTone.ERROR) else showOwnIcon()
        }
    }

    private fun confirmDelete(icon: Long) = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.own_icon_delete))
            .setMessage(getString(R.string.own_icon_delete_desc))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                OwnIcon.delete(this, icon)
                showOwnIcon()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }
}
