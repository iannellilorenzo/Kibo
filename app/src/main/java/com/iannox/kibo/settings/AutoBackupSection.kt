package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection
import java.io.File

/** The rows of [AutoBackup]. */
internal fun SettingsActivity.createAutoBackupRows(): Array<View> {
    val rows = DependentRows()
    fun <V : View> add(row: V) = rows.addHidden(row) { BackupSettings.AUTO_BACKUP.get(this) }
    fun <V : View> addOfStickers(row: V, applies: () -> Boolean = { true }) =
        rows.addHidden(row) { BackupSettings.AUTO_BACKUP.get(this) && BackupSettings.AUTO_BACKUP_STICKERS.get(this) && applies() }
    val all = arrayOf<View>(
        switchRow(R.string.auto_backup, getString(R.string.auto_backup_desc), BackupSettings.AUTO_BACKUP, store = { on ->
            if (on) startAutoBackup() else AutoBackup.stop(this)
        }),
        add(tapRow(R.string.auto_backup_now, ::autoBackupState, ::backUpNow)),
        add(tapRow(R.string.auto_backup_restore, { getString(R.string.auto_backup_restore_desc) }) { askCopyToRestore() }),
        add(tapRow(R.string.auto_backup_folder, ::autoBackupFolder) { pickBackupFolder() }),
        add(tapRow(R.string.auto_backup_content, ::autoBackupContent) { askAutoBackupContent(R.string.set) {} }),
        add(choiceSection(
            R.string.auto_backup_every, R.string.auto_backup_every_desc, BackupSettings.AUTO_BACKUP_DAYS,
            1 to R.string.auto_backup_day, 7 to R.string.auto_backup_week, 30 to R.string.auto_backup_month
        )),
        add(titledSection(R.string.auto_backup_copies, R.string.auto_backup_copies_desc, segmentedSelector(
            R.string.auto_backup_copies, BackupSettings.AUTO_BACKUP_COPIES, listOf(3, 5, 10).map { it to it.toString() }
        ))),
        add(switchRow(R.string.auto_backup_stickers, R.string.auto_backup_stickers_desc, BackupSettings.AUTO_BACKUP_STICKERS) { rows.refresh() }),
        addOfStickers(tapRow(R.string.auto_backup_which_stickers, ::autoBackupStickers, ::askStickers)),
        addOfStickers(switchRow(R.string.backup_templates, R.string.backup_templates_desc, StickerSettings.BACKUP_TEMPLATES) { rows.refresh() }),
        addOfStickers(switchRow(R.string.backup_template_photos, R.string.backup_template_photos_desc, StickerSettings.BACKUP_TEMPLATE_PHOTOS)) {
            StickerSettings.BACKUP_TEMPLATES.get(this)
        },
        addOfStickers(titledSection(R.string.auto_backup_sticker_copies, R.string.auto_backup_sticker_copies_desc, segmentedSelector(
            R.string.auto_backup_sticker_copies, BackupSettings.AUTO_BACKUP_STICKER_COPIES, listOf(1, 2, 3).map { it to it.toString() }
        )))
    )
    rows.refresh()
    settingRowRefreshers += rows::refresh
    return all
}

private fun SettingsActivity.autoBackupStickers(): String {
    val folders = StickerFolders.leftOutOf(this, StickerFolders.Backup.AUTOMATIC)
        .map { StickerFolders.find(this, it)?.emoji ?: getString(R.string.backup_stickers_no_folder) }
    val hasSingles = AutoBackup.leftOut(this)[Part.STICKERS].orEmpty()
        .any { it == StickersBackup.TEMPLATES_ID || File(Stickers.folder(this), it).exists() }
    if (folders.isEmpty()) return getString(if (hasSingles) R.string.auto_backup_stickers_but_some else R.string.auto_backup_stickers_all)
    val without = getString(R.string.auto_backup_sticker_folders_without, folders.joinToString(", "))
    return if (hasSingles) getString(R.string.auto_backup_stickers_and_some, without) else without
}

private fun SettingsActivity.askStickers() {
    val name = rowTitle("")
    lateinit var folders: StickerBackupChoice
    val singles = ItemChoice.toExport(this, AutoBackup.leftOut(this)) { folders.foldersLeftOut }
    fun tell() {
        name.text = singles.leftOutText(Part.STICKERS, folders::isInFolders) ?: getString(R.string.auto_backup_stickers_one_by_one)
    }
    folders = StickerBackupChoice(this, StickerFolders.Backup.AUTOMATIC, onChange = ::tell)
    inBackground({ StickersBackup.sizes(this) }) { sizes ->
        if (sizes == null || sizes.groups.isEmpty()) return@inBackground showNotice(getString(R.string.no_stickers_yet))
        folders.show(sizes) { Formatter.formatShortFileSize(this, it) }
        tell()
        val oneByOne = withButton(name, R.string.export_choose, R.string.export_choose_desc, Part.STICKERS) { singles.show(Part.STICKERS, onChange = ::tell) }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.auto_backup_which_stickers))
            .setView(listOfBoxes(listOf(folders.view.apply { setPadding(0, 0, 0, 0) }, oneByOne)))
            .setPositiveButton(getString(R.string.set)) { _, _ ->
                AutoBackup.leaveOut(this, singles.leftOut)
                folders.store()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }
}

/** Asks what the backups carry, and keeps the answer for those to come. */
private fun SettingsActivity.askAutoBackupContent(confirm: Int, onSet: () -> Unit) =
    askWhatToInclude(R.string.auto_backup_content, AUTO_BACKUP_CHOICES, AutoBackup.choices(this), confirm, AutoBackup.leftOut(this)) { choices, leftOut ->
        AutoBackup.setChoices(this, choices)
        AutoBackup.leaveOut(this, leftOut)
        onSet()
    }

/** The switch goes back by itself, and is on once all that has to be asked was answered. */
private fun SettingsActivity.startAutoBackup() {
    showSettingsAsStored()
    val isLocked = BackupSettings.BACKUP_LOCKED.get(this)
    askAutoBackupContent(if (isLocked) R.string.enter_next else R.string.auto_backup_pick) {
        if (isLocked) askAutoBackupPassword(R.string.auto_backup_pick, ::pickBackupFolder) else {
            AutoBackup.setKey(this, null)
            pickBackupFolder()
        }
    }
}

private fun SettingsActivity.askAutoBackupPassword(confirm: Int, onSet: () -> Unit) = askNewPassword(confirm) { password ->
    inBackground({ BackupLock.Key.of(password) }) { key ->
        AutoBackup.setKey(this, key)
        if (key != null) onSet()
    }
}

/** The automatic backups are locked by the same switch, but with nobody there to ask for the password. */
internal fun SettingsActivity.lockBackups(on: Boolean) {
    fun store() = BackupSettings.BACKUP_LOCKED.set(this, on)
    if (!on) {
        AutoBackup.setKey(this, null)
        return store()
    }
    if (!BackupSettings.AUTO_BACKUP.get(this)) return store()
    showSettingsAsStored()
    askAutoBackupPassword(R.string.set, ::store)
}

/** For a switch whose tap only asks. Posted: it is still being told of the tap. */
private fun SettingsActivity.showSettingsAsStored() {
    window.decorView.post { for (refresh in settingRowRefreshers) refresh() }
}

internal fun SettingsActivity.onBackupFolderPicked(folder: Uri) {
    if (orNull { AutoBackup.start(this, folder) } == null) return tellBackup(AutoBackup.Result.NO_FOLDER)
    backUpNow()
}

private fun SettingsActivity.backUpNow() {
    if (AutoBackup.needsPassword(this)) askAutoBackupPassword(R.string.set) { AutoBackup.run(this, ::tellBackup) }
    else AutoBackup.run(this, ::tellBackup)
}

private fun SettingsActivity.tellBackup(result: AutoBackup.Result) {
    if (isDestroyed) return
    when (result) {
        AutoBackup.Result.SAVED -> showNotice(getString(R.string.auto_backup_saved), NoticeTone.SUCCESS)
        AutoBackup.Result.NOTHING_NEW -> showNotice(getString(R.string.auto_backup_nothing_new))
        AutoBackup.Result.NO_FOLDER -> showNotice(getString(R.string.auto_backup_no_folder), NoticeTone.ERROR, title = getString(R.string.not_saved))
        AutoBackup.Result.NOT_MADE -> showNotice(getString(R.string.auto_backup_not_made), NoticeTone.ERROR, title = getString(R.string.not_saved))
        AutoBackup.Result.NO_PASSWORD -> showNotice(getString(R.string.auto_backup_no_password), NoticeTone.ERROR, title = getString(R.string.not_saved))
    }
}

private fun SettingsActivity.autoBackupState(): String = when {
    BackupSettings.AUTO_BACKUP.get(this) && AutoBackup.needsPassword(this) -> getString(R.string.auto_backup_no_password)
    AutoBackup.hasFailed(this) -> getString(R.string.auto_backup_no_folder)
    AutoBackup.wasNotMade(this) -> getString(R.string.auto_backup_not_made)
    else -> AutoBackup.doneAt(this)?.let { getString(R.string.auto_backup_last, dateAndTime(it)) } ?: getString(R.string.auto_backup_never)
}

private fun SettingsActivity.autoBackupFolder(): String {
    // "primary:Documents/Kibo": the part of the user's is after the name of the memory.
    val path = AutoBackup.folder(this)?.let { orNull { DocumentsContract.getTreeDocumentId(it) } }?.substringAfter(':')
    return if (path.isNullOrEmpty()) getString(R.string.auto_backup_folder_none) else path
}

private fun SettingsActivity.autoBackupContent(): String {
    val choices = AutoBackup.choices(this)
    val also = choices.joinToString(", ") { getString(it.title) }
    val content = if (also.isEmpty()) getString(R.string.auto_backup_only_settings) else getString(R.string.auto_backup_settings_and, also)
    val isWhole = AutoBackup.leftOut(this).none { (part, ids) -> ids.isNotEmpty() && (part == Part.SETTINGS || part in choices) }
    return if (isWhole) content else getString(R.string.auto_backup_but_some, content)
}
