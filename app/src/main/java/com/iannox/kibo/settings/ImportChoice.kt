package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.ui.checkBox
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.showStyled

/**
 * Which things of a [backup] come along, part by part: lists what each would add to what is here or, of the settings, what
 * would change and how. All of them do, until the user leaves some out.
 */
internal class ImportChoice(private val activity: SettingsActivity, private val backup: String) {
    private val outOf = HashMap<Part, MutableSet<String>>()
    /** What stays out of each part, as [SettingsBackup.import] wants it. */
    val leftOut: Map<Part, Set<String>> get() = outOf

    fun show(part: Part, onChange: () -> Unit) = with(activity) {
        val list = Ticks(outOf.getOrPut(part) { HashSet() }, onChange)
        if (part == Part.SETTINGS) inBackground({ SettingsBackup.changesIn(this, backup) }) { changes -> changes?.let { listChanges(list, it) } }
        else inBackground({
            val items = SettingsBackup.newIn(this, backup, part)
            items to items.filter { it.picture != null }.take(BackupItem.MAX_PICTURES).mapNotNull { item ->
                orNull { item.picture?.invoke()?.let { small(it, dp(PICTURE_DP)) } }?.let { item to it }
            }
        }) { found -> found?.let { (items, pictures) -> listItems(list, part, items, pictures) } }
        AlertDialog.Builder(this)
            .setTitle(getString(part.title))
            .setView(ScrollView(this).apply { addView(list.view) })
            .setPositiveButton(getString(R.string.done), null)
            .showStyled()
    }

    /** By the names they have on their pages: those never opened are made now, and the list grows with them. */
    private fun listChanges(list: Ticks, changes: Map<String, Any?>) = with(activity) {
        fun fill() {
            val named = changes.mapNotNull { (key, value) -> changeables.find(key)?.let { it to value } }
            // Colors used last, orders, what is folded: nobody ever set them by name.
            val others = changes.keys - named.mapTo(HashSet()) { (changed, _) -> changed.key }
            list.start(changes.keys)
            for ((changed, value) in named) {
                val label = SpannableStringBuilder(changed.title)
                changed.describeChange(value)?.let { label.append("\n").append(it, RelativeSizeSpan(0.85f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                list.add(setOf(changed.key), label)
            }
            if (others.isNotEmpty()) list.add(others, resources.getQuantityString(R.plurals.import_unnamed, others.size, others.size))
        }
        fill()
        pages.makeAhead(::fill)
    }

    private fun listItems(list: Ticks, part: Part, items: List<BackupItem>, pictures: List<Pair<BackupItem, Bitmap>>) = with(activity) {
        list.start(items.mapTo(HashSet()) { it.id })
        val shown = pictures.mapTo(HashSet()) { (item, _) -> item.id }
        for (item in items) if (item.templates > 0) {
            shown += item.id
            list.add(setOf(item.id), resources.getQuantityString(R.plurals.templates_count, item.templates, item.templates))
        }
        list.addPictures(pictures, getString(part.title))
        for (item in items.filter { it.name.isNotBlank() && it.id !in shown }.distinctBy { it.id }.take(MAX_NAMES)) {
            shown += item.id
            list.add(setOf(item.id), item.name)
        }
        val more = items.mapTo(HashSet()) { it.id } - shown
        if (more.isNotEmpty()) list.add(more, resources.getQuantityString(R.plurals.import_more, more.size, more.size))
    }

    /** Things to tick, one by one or all together: those that are not are in [out]. */
    private inner class Ticks(private val out: MutableSet<String>, private val onChange: () -> Unit) {
        val view: LinearLayout = activity.column { setPadding(dp(20), dp(8), dp(20), 0) }
        private val refreshers = ArrayList<() -> Unit>()

        /** Lists anew, from one box for [all]. */
        fun start(all: Set<String>) {
            view.removeAllViews()
            refreshers.clear()
            if (all.size > 1) add(all, activity.getString(R.string.import_everything))
        }

        fun add(ids: Set<String>, label: CharSequence) {
            val box = activity.checkBox(label).apply {
                maxLines = 4
                setOnClickListener { put(ids, isChecked) }
            }
            follow { box.isChecked = ids.none { it in out } }
            view.addView(box, fullWidth())
        }

        fun addPictures(pictures: List<Pair<BackupItem, Bitmap>>, name: String) {
            val views = pictures.mapIndexed { i, (item, picture) ->
                ImageView(activity).apply {
                    val padding = activity.dp(4)
                    setPadding(padding, padding, padding, padding)
                    setImageBitmap(picture)
                    contentDescription = activity.getString(R.string.import_picture, name, i + 1)
                    setOnClickListener { put(setOf(item.id), item.id in out) }
                    follow { showIn(this, item.id !in out) }
                }
            }
            activity.evenRows(views, PICTURES_PER_ROW, PICTURE_DP).forEach(view::addView)
        }

        private fun follow(refresh: () -> Unit) {
            refreshers += refresh
            refresh()
        }

        private fun showIn(picture: ImageView, isIn: Boolean) {
            picture.isSelected = isIn
            picture.imageAlpha = if (isIn) 255 else 70
            picture.background = if (isIn) activity.pickedBox(radiusDp = 10) else null
        }

        private fun put(ids: Set<String>, isIn: Boolean) {
            if (isIn) out -= ids else out += ids
            for (refresh in refreshers) refresh()
            onChange()
        }
    }

    private companion object {
        const val PICTURES_PER_ROW = 4
        const val PICTURE_DP = 64

        // As many as anyone would look through. The others are ticked together.
        const val MAX_NAMES = 300

        /** Decoded no larger than twice [side]: there may be many. */
        fun small(picture: ByteArray, side: Int): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
            val sample = ClipboardHistory.sampleSize(options.outWidth, options.outHeight) { w, h -> maxOf(w, h) < side * 2 }
            return BitmapFactory.decodeByteArray(picture, 0, picture.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
