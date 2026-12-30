package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.textView

private const val PICTURES_PER_ROW = 4
private const val PICTURE_DP = 64

/** Lists what a [part] of a [backup] would add to what is here or, of the settings, what would change and how. */
internal fun SettingsActivity.showNews(backup: String, part: Part) {
    val content = column { setPadding(dp(24), dp(8), dp(24), 0) }
    if (part == Part.SETTINGS) inBackground({ SettingsBackup.changesIn(this, backup) }) { changes -> changes?.let { listChanges(content, it) } }
    else inBackground({
        SettingsBackup.newIn(this, backup, part).run { this to pictures.mapNotNull { orNull { small(it, dp(PICTURE_DP)) } } }
    }) { found -> found?.let { (news, pictures) -> listNews(content, news, pictures) } }
    AlertDialog.Builder(this)
        .setTitle(getString(part.title))
        .setView(ScrollView(this).apply { addView(content) })
        .setPositiveButton(getString(R.string.close), null)
        .showStyled()
}

/** By the names they have on their pages: those never opened are made now, and the list grows with them. */
private fun SettingsActivity.listChanges(content: LinearLayout, changes: Map<String, Any?>) {
    fun fill() {
        content.removeAllViews()
        val named = changes.mapNotNull { (key, value) -> changeables.find(key)?.let { it to value } }
        for ((changed, value) in named) {
            content.addView(rowTitle(changed.title).apply { setPadding(0, dp(8), 0, 0) })
            changed.describeChange(value)?.let { content.addView(rowSubtitle(it)) }
        }
        // Colors used last, orders, what is folded: nobody ever set them by name.
        val others = changes.size - named.size
        if (others > 0) content.addView(rowSubtitle(resources.getQuantityString(R.plurals.import_unnamed, others, others)).apply { setPadding(0, dp(12), 0, 0) })
    }
    fill()
    pages.makeAhead(::fill)
}

private fun SettingsActivity.listNews(content: LinearLayout, news: SettingsBackup.News, pictures: List<Bitmap>) {
    if (news.templates > 0) content.addView(rowTitle(resources.getQuantityString(R.plurals.templates_count, news.templates, news.templates)))
    val views = pictures.map { ImageView(this).apply { setImageBitmap(it) } }
    evenRows(views, PICTURES_PER_ROW, PICTURE_DP).forEach(content::addView)
    if (news.names.isNotEmpty()) content.addView(textView(news.names.joinToString("\n"), 15f) { setLineSpacing(dp(6).toFloat(), 1f) })
    if (news.more > 0) content.addView(rowSubtitle(resources.getQuantityString(R.plurals.import_more, news.more, news.more)).apply { setPadding(0, dp(8), 0, 0) })
}

/** Decoded no larger than twice [side]: there may be many. */
private fun small(picture: ByteArray, side: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / (sample * 2) >= side) sample *= 2
    return BitmapFactory.decodeByteArray(picture, 0, picture.size, BitmapFactory.Options().apply { inSampleSize = sample })
}
