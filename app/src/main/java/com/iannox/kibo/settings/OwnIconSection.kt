package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.REQ_OWN_ICON
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.titledSection

/** The [OwnIcon], or what makes one. */
internal fun SettingsActivity.createOwnIconSection(): View {
    fun make() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, OwnIconActivity::class.java), REQ_OWN_ICON)
    }
    val icon = OwnIcon.drawable(this)
    val content = if (icon == null) actionButton(getString(R.string.own_icon_pick), accent = false, onClick = ::make) else row {
        addView(ImageView(context).apply { setImageDrawable(icon) }, square(dp(64)).apply { marginEnd = dp(16) })
        addView(column {
            layoutParams = stretched()
            addView(actionButton(getString(R.string.own_icon_to_home), accent = false) {
                if (!OwnIcon.putOnHome(context)) showNotice(getString(R.string.own_icon_no_home), NoticeTone.ERROR)
            })
            addView(row {
                addView(smallButton(getString(R.string.change), ::make))
                addView(smallButton(getString(R.string.delete), ::confirmDeleteOwnIcon).margins { marginStart = dp(8) })
            })
        })
    }
    return titledSection(R.string.own_icon, R.string.own_icon_desc, content, topDp = 0)
}

private fun SettingsActivity.confirmDeleteOwnIcon() {
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.own_icon_delete))
        .setMessage(getString(R.string.own_icon_delete_desc))
        .setPositiveButton(getString(R.string.delete)) { _, _ ->
            OwnIcon.delete(this)
            recreate()
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}
