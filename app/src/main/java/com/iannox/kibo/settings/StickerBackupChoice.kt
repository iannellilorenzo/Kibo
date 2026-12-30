package com.iannox.kibo.settings

import android.widget.CheckBox
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.ui.checkBox
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth

/** Which folders of stickers go in a [backup], and how much that takes. Those of the last time are ticked. */
internal class StickerBackupChoice(
    private val activity: SettingsActivity,
    private val backup: StickerFolders.Backup = StickerFolders.Backup.SETTINGS,
    private val onChange: () -> Unit = {}
) {
    private val leftOut = StickerFolders.leftOutOf(activity, backup).toMutableSet()
    private var found: StickersBackup.Sizes? = null
    val view = activity.column { setPadding(dp(28), 0, 0, 0) }

    private val bytes get() = found?.run { templates + groups.filter { it.folder !in leftOut }.sumOf { it.bytes } } ?: 0L
    private val isTooLarge get() = bytes > StickersBackup.MAX_BYTES

    /** Why none of them goes, or null if they do. */
    val problem: Int? get() = when {
        !isTooLarge -> null
        view.childCount > 0 && (found?.templates ?: 0) <= StickersBackup.MAX_BYTES -> R.string.backup_stickers_too_many
        else -> R.string.backup_stickers_left_out
    }

    /** In characters of the file. */
    val size get() = if (isTooLarge) 0 else StickersBackup.charactersOf(bytes)

    /** [sizeText] says how much some bytes take. */
    fun show(sizes: StickersBackup.Sizes, sizeText: (Long) -> String) {
        found = sizes
        // With no folders there is nothing to choose, unless what is left was left out the last time.
        if (sizes.groups.size < 2 && sizes.groups.none { it.folder in leftOut }) return
        for (group in sizes.groups) view.addView(createBox(group, sizeText(group.bytes)), fullWidth())
    }

    private fun createBox(group: StickersBackup.Group, size: String): CheckBox = with(activity) {
        val name = StickerFolders.find(this, group.folder)?.emoji ?: getString(R.string.backup_stickers_no_folder)
        val count = resources.getQuantityString(R.plurals.stickers_count, group.stickers, group.stickers)
        checkBox(getString(R.string.backup_part_size, name, "$count, $size")).apply {
            isChecked = group.folder !in leftOut
            setOnClickListener {
                if (isChecked) leftOut -= group.folder else leftOut += group.folder
                onChange()
            }
        }
    }

    fun store() {
        // The keyboard may have deleted one meanwhile, whose number a new one would get.
        val folders = StickerFolders.all(activity).map { it.id } + StickerFolders.NONE
        StickerFolders.leaveOutOf(activity, backup, leftOut.intersect(folders))
    }
}
