package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.net.Uri
import com.iannox.kibo.R
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp

/** Lets a few pictures be made into one sticker, or each into its own: [separate] are those the screen was opened with. */
internal class CollageMaker(
    private val activity: Activity,
    private val separate: List<Uri>,
    private val work: LongWork,
    private val parts: VideoPart,
    private val draft: () -> StickerDraft?,
    /** Begins anew from these. */
    private val startWith: (List<Uri>) -> Unit
) {
    /** What to make of the pictures. */
    private enum class Way(val label: Int, val sizes: IntRange) {
        APART(R.string.collage_apart, Collage.SCENES),
        COLLAGE(R.string.collage_one, Collage.SIZES),
        SCENES(R.string.collage_scenes, Collage.SCENES)
    }

    /** Empty if they can not be one. */
    val view = activity.column()

    /** The collage of them, once made. */
    private var kept: Uri? = null

    /** It, as the user left it going back to [separate]. */
    private var arranged: Collage? = null

    private var isApart = true

    /** The ways there are, for the [pictures] the stickers are being made of. */
    fun show(pictures: List<Uri>) {
        isApart = pictures == separate
        show()
    }

    fun show() {
        if (separate.size !in Collage.SCENES) return
        remember()
        val shown = if (isApart) Way.APART else if (arranged?.inTurn == true) Way.SCENES else Way.COLLAGE
        val ways = Way.entries.filter { separate.size in it.sizes }.map { it to activity.getString(it.label) }
        view.removeAllViews()
        view.addView(activity.choiceButtons(ways, shown, radiusDp = 20) {
            if (it == Way.APART) {
                remember()
                startWith(separate)
            } else {
                putTogether(inTurn = it == Way.SCENES)
            }
        }.apply { setPadding(0, activity.dp(8), 0, activity.dp(4)) })
    }

    fun hide() = view.removeAllViews()

    private fun remember() {
        // Not there until it is read.
        arranged = draft()?.collage ?: arranged
    }

    /** The collage kept at [picture], null for anything else. Not for the main thread. */
    fun open(picture: Uri): Collage? = if (Collage.isOne(activity, picture)) arranged ?: Collage.open(activity, picture) else null

    private fun putTogether(inTurn: Boolean) {
        kept?.let {
            remember()
            arranged = arranged?.shown(inTurn)
            return startWith(listOf(it))
        }
        work.start(if (inTurn) R.string.scenes_working else R.string.collage_working, onCancel = ::show, { tell ->
            val cells = separate.mapIndexed { i, picture ->
                fun tellOfAll(done: Float) = tell((i + done) / separate.size)
                tellOfAll(0f)
                if (Stickers.isVideo(activity, picture)) cellOf(Collage.Cell.Source(picture, StickerClip()), ::tellOfAll)
                else Collage.Cell(Stickers.layerPicture(activity, picture))
            }
            Collage(Collage.timed(cells)).shown(inTurn).let { it to it.keep(activity) }
        }) { made ->
            if (made == null) {
                show()
                return@start activity.tellNotRead()
            }
            val (whole, file) = made
            kept = file
            arranged = whole
            startWith(listOf(file))
        }
    }

    /** Of a part of a video. Not for the main thread. */
    private fun cellOf(source: Collage.Cell.Source, onProgress: (Float) -> Unit) = Collage.Cell(
        Stickers.layerVideo(activity, source.video, source.clip, onProgress),
        sound = Stickers.layerSound(activity, source.video, source.clip),
        source = source
    )

    /** Asks for another part of the video in [cell]. */
    fun askPart(cell: Int, onChanged: () -> Unit) {
        val draft = draft() ?: return
        val source = draft.collage?.cells?.getOrNull(cell)?.source ?: return
        parts.ask(source.video, R.string.collage_part, source.clip) { clip ->
            work.start(R.string.collage_part_working, work = { tell -> cellOf(Collage.Cell.Source(source.video, clip), tell) }) { made ->
                if (made == null) return@start activity.tellNotRead()
                // Its place may be another one, if it was swapped before the question came up.
                draft.collage = draft.collage?.run {
                    val i = cells.indexOfFirst { it.source === source }
                    // Seen for as long as the part goes on, if there is room for it.
                    val lastsMs = made.picture.durationMs.coerceIn(Collage.MIN_SCENE_MS, longestMs(i.coerceAtLeast(0)))
                    with(i) { copy(picture = made.picture, sound = made.sound, source = made.source, lastsMs = lastsMs) }
                }
                onChanged()
            }
        }
    }
}
