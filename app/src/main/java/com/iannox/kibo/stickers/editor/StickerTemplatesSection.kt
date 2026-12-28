package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.widget.ImageView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.sharePack
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.uiColor

/** The [StickerTemplates], each as it looks on [picture]: a tap makes the sticker so. */
internal class StickerTemplatesSection(
    activity: Activity,
    draft: StickerDraft,
    private val picture: () -> Bitmap?
) : StickerSection(activity, draft) {
    private val tiles = activity.column()
    /** Those a template put there and nobody changed: another can take their place without asking. */
    private var worn: List<StickerLayer>? = null

    init {
        with(activity) {
            view.addView(rowSubtitle(getString(R.string.templates_desc), bottomDp = 8))
            view.addView(tiles)
            view.addView(actionButton(getString(R.string.template_save), accent = false, ::save).below(8))
        }
        load()
    }

    /** What a finger changes on the preview is no part of a template. */
    override fun refresh() = Unit

    /** Off the main thread, and told on it unless the screen is gone: null if [work] could not be done. */
    private fun <T> inBackground(work: () -> T?, use: (T?) -> Unit) = Thread {
        val done = try {
            work()
        } catch (_: Throwable) {
            // The memory may end too.
            null
        }
        activity.runOnUiThread { if (!activity.isDestroyed) use(done) }
    }.start()

    private fun load() {
        // A video goes on writing its frames in the one on show.
        val picture = try {
            picture()?.run { copy(Bitmap.Config.ARGB_8888, false) }
        } catch (_: OutOfMemoryError) {
            null
        }
        val design = draft.design
        inBackground({
            // Also those that can not be read any more: they are there, and the user may delete them.
            StickerTemplates.all(activity).map { it to tile(it, design, picture) }
        }) { show(it.orEmpty()) }
    }

    private class Tile(val sample: Bitmap, val hasPhotos: Boolean)

    private fun tile(id: String, design: StickerDesign, picture: Bitmap?): Tile? = try {
        StickerTemplates.read(activity, id)?.let { Tile(StickerTemplates.sample(design.wearing(it.design), picture), it.hasPhotos) }
    } catch (_: Throwable) {
        null
    }

    private fun show(templates: List<Pair<String, Tile?>>) = with(activity) {
        tiles.removeAllViews()
        if (templates.isEmpty()) return@with tiles.addView(rowSubtitle(getString(R.string.templates_none), bottomDp = 8))
        evenRows(templates.mapIndexed { i, (id, tile) ->
            ImageView(this).apply {
                contentDescription = getString(R.string.template_number, i + 1)
                setImageBitmap(tile?.sample)
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = rippleBackground(12, uiColor(R.color.key_action_bg))
                setOnClickListener { pick(id) }
                setOnLongClickListener {
                    if (tile == null) askToDelete(id) else askWhatToDo(id, tile.hasPhotos)
                    true
                }
            }
        }, perRow = 3, heightDp = 100).forEach(tiles::addView)
    }

    private fun pick(id: String): Unit = with(activity) {
        val layers = draft.design.layers
        if (layers.isEmpty() || layers == worn) return@with wear(id)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.template_replace))
            .setMessage(getString(R.string.template_replace_message))
            .setPositiveButton(getString(R.string.template_use)) { _, _ -> wear(id) }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun wear(id: String) = inBackground({ StickerTemplates.read(activity, id) }) { template ->
        // On another page by now, its layers would change under the finger.
        if (!view.isAttachedToWindow) return@inBackground
        if (template == null) return@inBackground tell(R.string.template_not_read)
        draft.wear(template)
        worn = draft.design.layers
    }

    private fun save() {
        val template = draft.template()
        when {
            template.isEmpty -> tell(R.string.template_nothing)
            StickerTemplates.all(activity).size >= StickerTemplates.MAX ->
                tell(activity.getString(R.string.templates_full, StickerTemplates.MAX))
            else -> inBackground({ StickerTemplates.add(activity, template) }) {
                tell(if (it == null) R.string.template_not_saved else R.string.template_saved)
                load()
            }
        }
    }

    private fun askWhatToDo(id: String, hasPhotos: Boolean): Unit = with(activity) {
        val withPhotos = materialSwitch(true) {}
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.template_share))
            .setView(column {
                setPadding(dp(20), dp(4), dp(20), 0)
                addView(rowSubtitle(getString(R.string.template_share_desc), bottomDp = 12))
                if (hasPhotos) addView(toggleRow(R.string.template_photos, R.string.template_photos_desc, withPhotos))
            })
            .setPositiveButton(getString(R.string.sticker_folder_share)) { _, _ -> share(id, withPhotos.isChecked) }
            .setNeutralButton(getString(R.string.delete)) { _, _ -> delete(id) }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun share(id: String, withPhotos: Boolean) = inBackground({
        StickerTemplates.kept(activity, id, withPhotos)?.let { it to StickerArchive.prepare(activity, activity.getString(R.string.template), it) }
    }) { prepared ->
        val (template, file) = prepared ?: return@inBackground tell(R.string.template_not_read)
        when {
            template.isEmpty -> tell(R.string.template_only_photos)
            file == null -> tell(R.string.template_not_read)
            else -> activity.sharePack(file)
        }
    }

    private fun delete(id: String) = inBackground({ StickerTemplates.delete(activity, id) }) { load() }

    private fun askToDelete(id: String): Unit = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.template_delete))
            .setPositiveButton(getString(R.string.delete)) { _, _ -> delete(id) }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun tell(message: Int) = tell(activity.getString(message))

    private fun tell(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
