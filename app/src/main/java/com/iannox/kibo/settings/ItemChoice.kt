package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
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

/** Which things of a backup come along, part by part. All of them do, until the user leaves some out. */
internal class ItemChoice private constructor(
    private val activity: SettingsActivity,
    /** The settings there are, each with a value for [describe] to tell. */
    private val settings: () -> Map<String, Any?>,
    /** What there is of the other parts. */
    private val items: (Part) -> List<BackupItem>,
    private val describe: (Changeable, Any?) -> String?,
    /** What was left out the last time. */
    private val before: Map<Part, Set<String>> = emptyMap()
) {
    private val outOf = before.mapValuesTo(HashMap()) { (_, ids) -> ids.toMutableSet() }
    /** What there still is of the parts something was left out of [before]. */
    private var here = emptyMap<Part, Set<String>>()
    /** How many templates go under one id. */
    private var templates = 1

    /** What stays out of each part, as [SettingsBackup] wants it. */
    val leftOut: Map<Part, Set<String>> get() = outOf.mapValues { (_, ids) -> ids.toSet() }

    /** Finds out what of [before] is still there to be left out, but for the stickers: see [StickerBackupChoice.isInFolders]. Not for the main thread. */
    fun lookAround() {
        here = (before.keys - Part.STICKERS).associateWith { part -> if (part == Part.SETTINGS) settings().keys else items(part).mapTo(HashSet()) { it.id } }
    }

    /** How many things of a [part] the user left out, in words; null for none. Only [among] those that would come. */
    fun leftOutText(part: Part, among: (String) -> Boolean = { true }): String? {
        val n = outOf[part].orEmpty().filter { here[part]?.contains(it) != false && among(it) }.sumOf { if (it == StickersBackup.TEMPLATES_ID) templates else 1 }
        return if (n == 0) null else activity.resources.getQuantityString(R.plurals.import_left_out, n, n)
    }

    /** Tells [onChange] of each thing left out or taken back, and [onClose] once it is over. */
    fun show(part: Part, onClose: () -> Unit = {}, onChange: () -> Unit) = with(activity) {
        val list = Ticks(outOf.getOrPut(part) { HashSet() }, onChange)
        if (part == Part.SETTINGS) inBackground(settings) { found -> found?.let { listSettings(list, it) } }
        else inBackground({
            val items = items(part)
            val withPicture = items.filter { it.picture != null }.take(MAX_SHOWN)
            // Not as sharp where there are many, for all of them to be in the memory together.
            val side = dp(PICTURE_DP) * if (withPicture.size > BackupItem.MAX_PICTURES) 1 else 2
            items to withPicture.mapNotNull { item -> orNull { item.picture?.invoke()?.let { small(it, side) } }?.let { item to it } }
        }) { found -> found?.let { (items, pictures) -> listItems(list, part, items, pictures) } }
        AlertDialog.Builder(this)
            .setTitle(getString(part.title))
            .setView(ScrollView(this).apply { addView(list.view) })
            .setPositiveButton(getString(R.string.done), null)
            .setOnDismissListener { onClose() }
            .showStyled()
    }

    /** By the names they have on their pages: those never opened are made now, and the list grows with them. */
    private fun listSettings(list: Ticks, settings: Map<String, Any?>) = with(activity) {
        fun fill() {
            val named = settings.mapNotNull { (key, value) -> changeables.find(key)?.let { it to value } }
            // Colors used last, orders, what is folded: nobody ever set them by name.
            val others = settings.keys - named.mapTo(HashSet()) { (setting, _) -> setting.key }
            list.start(settings.keys)
            for ((setting, value) in named) {
                val label = SpannableStringBuilder(setting.title)
                describe(setting, value)?.let { label.append("\n").append(it, RelativeSizeSpan(0.85f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                list.add(setOf(setting.key), label)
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
            templates = item.templates
            list.add(setOf(item.id), resources.getQuantityString(R.plurals.templates_count, item.templates, item.templates))
        }
        list.addPictures(pictures, getString(part.title))
        for (item in items.filter { it.name.isNotBlank() && it.id !in shown }.distinctBy { it.id }.take(MAX_SHOWN)) {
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

    companion object {
        /** Of what a [backup] would add to what is here or, of the settings, of what would change and how. */
        fun toImport(activity: SettingsActivity, backup: String) = ItemChoice(
            activity, { SettingsBackup.changesIn(activity, backup) }, { SettingsBackup.newIn(activity, backup, it) }, { setting, value -> setting.describeChange(value) }
        )

        /** Of all a new backup may have, but for the stickers in the folders [without]. Starts from what was left out [before]. */
        fun toExport(activity: SettingsActivity, before: Map<Part, Set<String>> = emptyMap(), without: () -> Set<Int>) = ItemChoice(
            activity, { SettingsBackup.changedHere(activity) }, { SettingsBackup.itemsHere(activity, it, without()) },
            { setting, _ -> if (setting.isChanged()) setting.describe() else null }, before
        )

        private const val PICTURES_PER_ROW = 4
        private const val PICTURE_DP = 64

        // As many as anyone would look through. The others are ticked together.
        private const val MAX_SHOWN = 300

        /** Decoded smaller than [side]: there may be many. */
        private fun small(picture: ByteArray, side: Int): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
            val sample = ClipboardHistory.sampleSize(options.outWidth, options.outHeight) { w, h -> maxOf(w, h) < side }
            return BitmapFactory.decodeByteArray(picture, 0, picture.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
