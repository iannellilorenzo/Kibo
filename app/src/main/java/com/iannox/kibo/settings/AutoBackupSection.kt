package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection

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
        add(tapRow(R.string.auto_backup_content, ::autoBackupContent) {
            askWhatToInclude(AUTO_BACKUP_CHOICES, AutoBackup.choices(this), R.string.set) { choices, _ -> AutoBackup.setChoices(this, choices) }
        }),
        add(choiceSection(
            R.string.auto_backup_every, R.string.auto_backup_every_desc, BackupSettings.AUTO_BACKUP_DAYS,
            1 to R.string.auto_backup_day, 7 to R.string.auto_backup_week, 30 to R.string.auto_backup_month
        )),
        add(titledSection(R.string.auto_backup_copies, R.string.auto_backup_copies_desc, segmentedSelector(
            R.string.auto_backup_copies, BackupSettings.AUTO_BACKUP_COPIES, listOf(3, 5, 10).map { it to it.toString() }
        ))),
        add(switchRow(R.string.auto_backup_stickers, R.string.auto_backup_stickers_desc, BackupSettings.AUTO_BACKUP_STICKERS) { rows.refresh() }),
        addOfStickers(tapRow(R.string.auto_backup_sticker_folders, ::autoBackupStickerFolders, ::askStickerFolders)) {
            StickerFolders.all(this).isNotEmpty() || StickerFolders.leftOutOf(this, StickerFolders.Backup.AUTOMATIC).isNotEmpty()
        },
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

private fun SettingsActivity.autoBackupStickerFolders(): String {
    val leftOut = StickerFolders.leftOutOf(this, StickerFolders.Backup.AUTOMATIC)
    if (leftOut.isEmpty()) return getString(R.string.auto_backup_sticker_folders_all)
    val names = leftOut.map { StickerFolders.find(this, it)?.emoji ?: getString(R.string.backup_stickers_no_folder) }
    return getString(R.string.auto_backup_sticker_folders_without, names.joinToString(", "))
}

private fun SettingsActivity.askStickerFolders() = inBackground({ StickersBackup.sizes(this) }) { sizes ->
    if (sizes == null || sizes.groups.isEmpty()) return@inBackground showNotice(getString(R.string.no_stickers_yet))
    val choice = StickerBackupChoice(this, StickerFolders.Backup.AUTOMATIC)
    choice.show(sizes) { Formatter.formatShortFileSize(this, it) }
    // All in one place, there is nothing to tell apart.
    if (choice.view.childCount == 0) return@inBackground showNotice(getString(R.string.auto_backup_sticker_folders_all))
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.auto_backup_sticker_folders))
        .setView(listOfBoxes(listOf(choice.view.apply { setPadding(0, 0, 0, 0) })))
        .setPositiveButton(getString(R.string.set)) { _, _ -> choice.store() }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

/** The switch goes back by itself, and is on once all that has to be asked was answered. */
private fun SettingsActivity.startAutoBackup() {
    showSettingsAsStored()
    val isLocked = BackupSettings.BACKUP_LOCKED.get(this)
    askWhatToInclude(AUTO_BACKUP_CHOICES, AutoBackup.choices(this), if (isLocked) R.string.enter_next else R.string.auto_backup_pick) { choices, _ ->
        AutoBackup.setChoices(this, choices)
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
        AutoBackup.Result.NO_PASSWORD -> showNotice(getString(R.string.auto_backup_no_password), NoticeTone.ERROR, title = getString(R.string.not_saved))
    }
}

private fun SettingsActivity.autoBackupState(): String = when {
    BackupSettings.AUTO_BACKUP.get(this) && AutoBackup.needsPassword(this) -> getString(R.string.auto_backup_no_password)
    AutoBackup.hasFailed(this) -> getString(R.string.auto_backup_no_folder)
    else -> AutoBackup.doneAt(this)?.let { getString(R.string.auto_backup_last, dateAndTime(it)) } ?: getString(R.string.auto_backup_never)
}

private fun SettingsActivity.autoBackupFolder(): String {
    // "primary:Documents/Kibo": the part of the user's is after the name of the memory.
    val path = AutoBackup.folder(this)?.let { orNull { DocumentsContract.getTreeDocumentId(it) } }?.substringAfter(':')
    return if (path.isNullOrEmpty()) getString(R.string.auto_backup_folder_none) else path
}

private fun SettingsActivity.autoBackupContent(): String {
    val also = AutoBackup.choices(this).joinToString(", ") { getString(it.title) }
    return if (also.isEmpty()) getString(R.string.auto_backup_only_settings) else getString(R.string.auto_backup_settings_and, also)
}
