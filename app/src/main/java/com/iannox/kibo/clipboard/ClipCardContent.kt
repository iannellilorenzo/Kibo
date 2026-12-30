package com.iannox.kibo.clipboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.pictures.RetouchDrafts
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.textView

/** What a clip is, on its card. */
internal class ClipCardContent(private val host: PanelHost, private val look: ClipLook) {
    /** Each puts the time a clip has left in the card that shows it. */
    private val times = ArrayList<() -> Unit>()
    private val context = host.view.context
    private val palette get() = host.palette
    private val thumbnails = Thumbnails(KiboClipboardProvider.getImagesDir(context), MAX_CACHED, forWideViews = true)
    private val pictures = HashMap<ImageView, String>()
    private fun dp(value: Int) = context.dp(value)

    fun picture(clip: ClipboardHistory.Entry, fileName: String): View = FrameLayout(context).apply {
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            pictures[this] = fileName
            contentDescription = context.getString(R.string.image)
            background = context.roundedBox(palette.background, 6)
            clipToOutline = true
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        if (RetouchDrafts.has(context, fileName)) addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_sticker_edit)
            contentDescription = context.getString(R.string.retouch_draft)
            imageTintList = ColorStateList.valueOf(palette.keyEnterText)
            background = context.roundedBox(palette.keyEnterBg, 12)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(4), 0) })
        addView(look.boldText(timeLeft(context, clip), 10f).apply {
            times += { text = timeLeft(context, clip) }
            background = context.roundedBox(palette.popupBg, 6)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
    }

    /** What the user calls it, over what it says. */
    fun name(name: String): View = look.boldText(name, 13f).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    fun text(clip: ClipboardHistory.Entry, maxLines: Int): View = context.textView(clip.text, 13.5f, color = palette.keyText) {
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        if (clip.name != null) alpha = 0.75f
    }

    fun time(clip: ClipboardHistory.Entry): View = look.boldText(timeLeft(context, clip), 10.5f).apply {
        times += { text = timeLeft(context, clip) }
        gravity = Gravity.END
        alpha = 0.5f
        if (ClipboardHistory.isForever(context, clip)) contentDescription = context.getString(R.string.clip_forever)
    }

    fun updateTimes() {
        for (update in times) update()
    }

    /** The cards are about to go. */
    fun forgetCards() {
        times.clear()
        pictures.keys.forEach(thumbnails::forget)
        pictures.clear()
    }

    /** Reads the pictures within a screenful of what [scroller] shows, and lets go of the others. */
    fun showPicturesNear(scroller: ScrollView) {
        val list = scroller.getChildAt(0) as? ViewGroup ?: return
        if (scroller.height == 0) return
        val top = scroller.scrollY - scroller.height
        val bottom = scroller.scrollY + 2 * scroller.height
        for ((picture, fileName) in pictures) {
            if (!picture.isLaidOut) continue
            val place = Rect(0, 0, picture.width, picture.height).also { list.offsetDescendantRectToMyCoords(picture, it) }
            val isNear = place.top <= bottom && place.bottom >= top
            if (isNear == (picture.tag == fileName)) continue
            if (isNear) {
                thumbnails.show(fileName, picture)
            } else {
                thumbnails.forget(picture)
                picture.setImageDrawable(null)
            }
        }
    }

    /** Which one it is of those picked, or null for one that can be. */
    fun place(number: Int?): View = look.boldText(number?.toString().orEmpty(), 12f).apply {
        gravity = Gravity.CENTER
        setTextColor(palette.keyEnterText)
        background = if (number != null) oval(palette.keyEnterBg) else oval(palette.background).apply { setStroke(dp(2), palette.keyEnterBg) }
    }

    private fun timeLeft(context: Context, clip: ClipboardHistory.Entry): String {
        val expiresAt = ClipboardHistory.expiresAt(context, clip) ?: return "∞"
        val left = expiresAt - System.currentTimeMillis()
        return if (left > 2 * DAY_MS) context.getString(R.string.clip_days_left, (left + DAY_MS - 1) / DAY_MS) else timeLeft(left)
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60_000L

        /** At least those near sight, or a list built again would blink. */
        private const val MAX_CACHED = 24

        /** Rounded up to the minute, so a clip still there never says zero. */
        fun timeLeft(ms: Long): String {
            val minutes = (ms.coerceAtLeast(0L) + 59_999L) / 60_000L
            return when {
                minutes < 60 -> "${minutes}m"
                minutes % 60 == 0L -> "${minutes / 60}h"
                else -> "${minutes / 60}h ${minutes % 60}m"
            }
        }
    }
}
