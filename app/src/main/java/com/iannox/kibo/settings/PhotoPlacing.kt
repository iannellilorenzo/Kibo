package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.view.MotionEvent
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.PhotoBackdrop
import com.iannox.kibo.themes.PhotoPlace
import com.iannox.kibo.themes.SavedPhoto
import com.iannox.kibo.themes.placeOf
import com.iannox.kibo.ui.PinchDrag
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.plainPill
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled

/** Has the user move a [photo] of [theme] about under the keys, and hands over where it is to be. */
@SuppressLint("ClickableViewAccessibility")
internal fun SettingsActivity.askPhotoPlace(theme: OwnTheme, photo: Long, onPick: (PhotoPlace) -> Unit) {
    var place = theme.placeOf(photo)
    val preview = KeyboardPreviewView(this)
    fun show() {
        preview.dress = { copy(photo = this.photo?.copy(picture = SavedPhoto(photo), place = place)) }
    }
    preview.themeSlot = { shownThemeSlot }
    show()
    val fingers = PinchDrag { dx, dy, factor, focusX, focusY ->
        val backdrop = preview.background as? PhotoBackdrop ?: return@PinchDrag
        place = backdrop.moved(dx, dy, factor, focusX, focusY)
        show()
    }
    preview.contentDescription = getString(R.string.keyboard_preview)
    preview.setOnTouchListener { _, event ->
        if (event.actionMasked == MotionEvent.ACTION_DOWN) preview.parent.requestDisallowInterceptTouchEvent(true)
        fingers.onTouch(event)
        true
    }
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.photo_place))
        .setView(ScrollView(this).apply {
            addView(column {
                setPadding(dp(16), dp(4), dp(16), 0)
                addView(rowSubtitle(getString(R.string.photo_place_desc), bottomDp = 12))
                addView(preview, fullWidth())
                addView(plainPill(getString(R.string.photo_place_middle)) {
                    place = PhotoPlace()
                    show()
                }.margins { topMargin = dp(12) })
            })
        })
        .setPositiveButton(getString(R.string.set)) { _, _ -> onPick(place) }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}
