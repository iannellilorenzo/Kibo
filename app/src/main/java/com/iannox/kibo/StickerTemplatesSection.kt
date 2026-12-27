package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.ImageView
import android.widget.Toast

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
            StickerTemplates.all(activity).map { it to thumbnail(it, design, picture) }
        }) { show(it.orEmpty()) }
    }

    private fun thumbnail(id: String, design: StickerDesign, picture: Bitmap?): Bitmap? = try {
        StickerTemplates.read(activity, id)?.let { template ->
            val under = picture ?: Bitmap.createBitmap(TILE_PX, TILE_PX, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF9E9E9E.toInt()) }
            val whole = design.wearing(template.design)
            val (width, height) = whole.size(under.width, under.height, TILE_PX)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                whole.draw(Canvas(it), width.toFloat(), height.toFloat(), under)
            }
        }
    } catch (_: Throwable) {
        null
    }

    private fun show(templates: List<Pair<String, Bitmap?>>) = with(activity) {
        tiles.removeAllViews()
        if (templates.isEmpty()) return@with tiles.addView(rowSubtitle(getString(R.string.templates_none), bottomDp = 8))
        evenRows(templates.mapIndexed { i, (id, thumbnail) ->
            ImageView(this).apply {
                contentDescription = getString(R.string.template_number, i + 1)
                setImageBitmap(thumbnail)
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = rippleBackground(12, uiColor(R.color.key_action_bg))
                setOnClickListener { pick(id) }
                setOnLongClickListener {
                    askToDelete(id)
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
            template.design.changesNothing && template.clip == null -> tell(R.string.template_nothing)
            StickerTemplates.all(activity).size >= StickerTemplates.MAX ->
                tell(activity.getString(R.string.templates_full, StickerTemplates.MAX))
            else -> inBackground({ StickerTemplates.add(activity, template) }) {
                tell(if (it == null) R.string.template_not_saved else R.string.template_saved)
                load()
            }
        }
    }

    private fun askToDelete(id: String): Unit = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.template_delete))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                inBackground({ StickerTemplates.delete(this, id) }) { load() }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun tell(message: Int) = tell(activity.getString(message))

    private fun tell(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val TILE_PX = 280
    }
}
