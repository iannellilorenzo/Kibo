package com.iannox.kibo.stickers

import android.app.Activity
import android.view.View
import android.widget.ImageView
import com.iannox.kibo.R
import com.iannox.kibo.settings.pickedBox
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.NearGrid
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.uiColor

private const val PER_ROW = 4

/** As many as a tall screen shows at once, and the rows around them. */
private const val KEPT = 80

/** The pictures [thumbnails] knows by these [names], in rows that scroll with the [header] above them. */
private fun Activity.pictureGrid(names: List<String>, thumbnails: Thumbnails, header: View, onGone: (View) -> Unit = {}, make: ImageView.(String) -> Unit) = NearGrid(
    this,
    names.mapIndexed { i, name ->
        {
            ImageView(this).apply {
                contentDescription = getString(R.string.sticker_number, i + 1)
                setPadding(dp(5), dp(5), dp(5), dp(5))
                thumbnails.show(name, this)
                make(name)
            }
        }
    },
    PER_ROW, rowPx = dp(82), sightPx = resources.displayMetrics.heightPixels,
    cellParams = { stretched(MATCH).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) } },
    onGone = {
        if (it is ImageView) thumbnails.forget(it)
        onGone(it)
    },
    header
)

/** All of the user's stickers, or only those with these [names], under a [header], to pick one by the name of its file. */
internal fun Activity.stickerGrid(header: View, names: List<String> = Stickers.all(this, StickerFolders.NONE), onPick: (String) -> Unit): View =
    pictureGrid(names, Thumbnails(Stickers.folder(this), KEPT), header) { name ->
        background = rippleBackground(12, uiColor(R.color.key_action_bg))
        setOnClickListener { onPick(name) }
    }.apply { body.setPadding(dp(17), 0, dp(17), 0) }

/** A grid of pictures to tick: those [picked] are, after each tap or [refresh]. A tap is for [onTap] to act on. */
internal class PickGrid(
    private val activity: Activity,
    names: List<String>,
    private val picked: Set<String>,
    thumbnails: Thumbnails,
    header: View,
    private val onTap: (String) -> Unit
) {
    private val near = HashMap<View, String>()

    val view: NearGrid = activity.pictureGrid(names, thumbnails, header, onGone = near::remove) { name ->
        near[this] = name
        show(this, name)
        setOnClickListener {
            onTap(name)
            show(this, name)
        }
    }

    fun refresh() {
        for ((picture, name) in near) show(picture, name)
    }

    private fun show(picture: View, name: String) = with(picture) {
        isSelected = name in picked
        background = if (isSelected) activity.pickedBox(12) else activity.rippleBackground(12, activity.uiColor(R.color.key_action_bg))
        alpha = if (isSelected) 1f else 0.55f
    }

    companion object {
        fun thumbnails(activity: Activity) = Thumbnails(Stickers.folder(activity), KEPT)

        /** Of pictures that are not files of Kibo's, each as [read] gives it. */
        fun thumbnails(read: (String) -> ByteArray?) = Thumbnails(KEPT, read)
    }
}
