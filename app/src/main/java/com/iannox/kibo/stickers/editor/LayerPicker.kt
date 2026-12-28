package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.emoji.askEmoji
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerPhoto
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.pickMedia
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.uiColor
import java.io.File

/** Asks for what goes over a sticker, and reads it into a layer. */
internal class LayerPicker(
    private val activity: Activity,
    private val work: LongWork,
    private val parts: VideoPart,
    /** How long what is under the layers goes on; null if it does not move by itself. */
    private val lastsMs: () -> Int?,
    private val onLayer: (StickerLayer) -> Unit,
    /** The photo for the letters of the text picked. */
    private val onTextPhoto: (LayerPicture) -> Unit
) : StickerLayersSection.Ask {
    override fun forEmoji(onPick: (String) -> Unit) = activity.askEmoji(R.string.sticker_emoji_pick, onPick = onPick)

    override fun forPicture(kind: StickerPhoto.Kind) = when (kind) {
        StickerPhoto.Kind.PHOTO -> activity.pickMedia("image/*", REQ_PHOTO)
        StickerPhoto.Kind.VIDEO -> activity.pickMedia("video/*", REQ_VIDEO)
        StickerPhoto.Kind.STICKER -> askSticker { addStill(Uri.fromFile(File(Stickers.folder(activity), it)), kind) }
    }

    override fun forTextPhoto() = activity.pickMedia("image/*", REQ_TEXT_PHOTO)

    /** What the user [picked] outside, for one of the requests made here. */
    fun onPicked(requestCode: Int, picked: Uri) {
        when (requestCode) {
            REQ_PHOTO -> addStill(picked, StickerPhoto.Kind.PHOTO)
            REQ_VIDEO -> addVideo(picked)
            REQ_TEXT_PHOTO -> activity.inBackground({ Stickers.fillPicture(activity, picked) }) {
                if (it == null) activity.tellNotRead() else onTextPhoto(it)
            }
        }
    }

    private fun addStill(picture: Uri, kind: StickerPhoto.Kind) =
        activity.inBackground({ Stickers.layerPicture(activity, picture) }) { add(it, kind) }

    private fun addVideo(video: Uri) {
        val first = StickerClip(lengthMs = lastsMs() ?: StickerClip.DEFAULT_MS, withSound = false)
        parts.ask(video, R.string.layer_video_part, first) { clip ->
            work.start(R.string.layer_video_working, work = { tell -> Stickers.layerVideo(activity, video, clip, tell) }) {
                add(it, StickerPhoto.Kind.VIDEO)
            }
        }
    }

    private fun add(picture: LayerPicture?, kind: StickerPhoto.Kind) =
        if (picture == null) activity.tellNotRead() else onLayer(StickerLayer(StickerPhoto(picture, kind)))

    private fun askSticker(onPick: (String) -> Unit): Unit = with(activity) {
        val thumbnails = Thumbnails(Stickers.folder(this), kept = 1)
        lateinit var dialog: AlertDialog
        val tiles = Stickers.all(this, StickerFolders.NONE).mapIndexed { i, name ->
            ImageView(this).apply {
                contentDescription = getString(R.string.sticker_number, i + 1)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = rippleBackground(12, uiColor(R.color.key_action_bg))
                thumbnails.show(name, this)
                setOnClickListener {
                    onPick(name)
                    dialog.dismiss()
                }
            }
        }
        if (tiles.isEmpty()) return Toast.makeText(this, getString(R.string.layer_no_stickers), Toast.LENGTH_LONG).show()
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.layer_pick_sticker))
            .setView(ScrollView(this).apply {
                addView(column {
                    setPadding(dp(20), dp(8), dp(20), 0)
                    evenRows(tiles, perRow = 4, heightDp = 70).forEach(::addView)
                })
            })
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private companion object {
        const val REQ_PHOTO = 1
        const val REQ_VIDEO = 2
        const val REQ_TEXT_PHOTO = 3
    }
}

internal fun Activity.tellNotRead() = Toast.makeText(this, getString(R.string.photo_not_read), Toast.LENGTH_LONG).show()
