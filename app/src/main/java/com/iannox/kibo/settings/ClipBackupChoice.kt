package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.view.Gravity
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.clipboard.ClipFolder
import com.iannox.kibo.clipboard.ClipFolders
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.uiColor

private const val SHOWN_CHARS = 80

/** Asks which of the [pinned] clips the backup carries, a folder at once or one by one. Those of the last time are ticked. */
internal fun SettingsActivity.askClipsToExport(pinned: List<ClipboardHistory.Entry>, onChosen: () -> Unit) {
    val chosen = pinned.filter { it.inBackup }.mapTo(HashSet()) { it.id }
    val thumbnails = Thumbnails(KiboClipboardProvider.getImagesDir(this), pinned.size)
    val byFolder = pinned.groupBy { it.folder }
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.backup_clips))
        .setView(ScrollView(this).apply {
            addView(column {
                setPadding(dp(20), dp(4), dp(20), 0)
                addView(rowSubtitle(getString(R.string.backup_clips_desc), bottomDp = 4))
                for (folder in ClipFolders.all(context) + null) {
                    byFolder[folder?.id ?: ClipFolders.NONE]?.let { addView(createChoices(folder, it, chosen, thumbnails), fullWidth()) }
                }
            })
        })
        .setPositiveButton(getString(R.string.choose_file)) { _, _ ->
            ClipboardHistory.chooseForBackup(this, chosen)
            onChosen()
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

/** The [clips] of a [folder], or of none, under a box for all of them. */
private fun SettingsActivity.createChoices(
    folder: ClipFolder?, clips: List<ClipboardHistory.Entry>, chosen: MutableSet<Long>, thumbnails: Thumbnails
) = column {
    val all = createBox(folder?.name ?: getString(R.string.clips_pinned)).apply {
        typeface = Typeface.DEFAULT_BOLD
        if (folder != null) buttonTintList = ColorStateList.valueOf(folder.color)
    }
    fun showAll() {
        all.isChecked = clips.all { it.id in chosen }
    }
    val boxes = clips.map { clip ->
        createBox(labelOf(clip)).apply {
            isChecked = clip.id in chosen
            setOnClickListener {
                if (isChecked) chosen += clip.id else chosen -= clip.id
                showAll()
            }
        }
    }
    all.setOnClickListener {
        for (clip in clips) if (all.isChecked) chosen += clip.id else chosen -= clip.id
        for (box in boxes) box.isChecked = all.isChecked
    }
    showAll()
    addView(all, fullWidth().apply { topMargin = dp(10) })
    for ((clip, box) in clips.zip(boxes)) addView(row {
        addView(box, stretched())
        clip.imageFileName?.let { fileName ->
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = roundedBox(uiColor(R.color.key_action_bg), 6)
                clipToOutline = true
                thumbnails.show(fileName, this)
            }, square(dp(40)))
        }
    }, fullWidth().apply { marginStart = dp(20) })
}

private fun SettingsActivity.createBox(label: CharSequence) = CheckBox(this).apply {
    text = label
    textSize = 14f
    gravity = Gravity.CENTER_VERTICAL
    maxLines = 2
    ellipsize = TextUtils.TruncateAt.END
    setTextColor(uiColor(R.color.key_text))
    buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
}

private fun SettingsActivity.labelOf(clip: ClipboardHistory.Entry): CharSequence {
    val says = if (clip.isImage) getString(R.string.image) else clip.text.take(SHOWN_CHARS).replace('\n', ' ')
    val name = clip.name ?: return says
    return SpannableStringBuilder()
        .append(name, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        .append(" · ").append(says)
}
