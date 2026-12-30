package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_SETTINGS
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.prefs.SettingsCopy
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection

/**
 * Whether a backup carries the personal words, the imported dictionaries, the learned words and pinned clips.
 * The last two are what the user wrote or keeps, which they may not want in a file they pass around.
 */
internal val DEFAULT_BACKUP_CHOICES get() = booleanArrayOf(true, true, false, false)

/** What those choices are of. */
internal val BACKUP_CHOICES = SettingsBackup.Part.entries - SettingsBackup.Part.SETTINGS

internal fun SettingsActivity.createBackupCard(): SettingsCard = plainCard(
    title = R.string.backup_title,
    body = column {
        addHeading(R.string.section_backup_by_hand)
        addGroup(createBackupSection())
        addGroup(switchRow(R.string.backup_locked, getString(R.string.backup_locked_desc), BackupSettings.BACKUP_LOCKED, store = ::lockBackups))
        addGroup(tapRow(R.string.sticker_backup, { getString(R.string.sticker_backup_elsewhere) }) { pages.open(R.string.page_stickers) })

        addHeading(R.string.section_settings_before)
        addGroup(switchRow(R.string.copy_before_reset, R.string.copy_before_reset_desc, BackupSettings.COPY_BEFORE_RESET))
        SettingsCopy.madeAt(context)?.let { madeAt ->
            addGroup(tapRow(R.string.settings_before_restore, { getString(R.string.settings_before_restore_desc, dateAndTime(madeAt)) }) { goBackToCopy() })
        }

        addHeading(R.string.section_backup_automatic)
        addGroup(*createAutoBackupRows())
    }
)

private fun SettingsActivity.createBackupSection() = titledSection(
    R.string.backup_settings, R.string.backup_desc,
    actionButton(getString(R.string.export_settings), onClick = ::askWhatToExport),
    actionButton(getString(R.string.import_settings)) { openFile(REQ_IMPORT_SETTINGS) },
    topDp = 0
)

private fun SettingsActivity.askWhatToExport() {
    val choices = DEFAULT_BACKUP_CHOICES
    // Those chosen the last time are the ones to go again.
    choices[3] = ClipboardHistory.entries(this).any { it.pinned && it.inBackup }
    val isLocked = BackupSettings.BACKUP_LOCKED.get(this)
    askWhatToInclude(choices, if (isLocked) R.string.enter_next else R.string.choose_file) {
        backupChoices = it
        fun chooseFile() = createFile("kibo_settings.json", "application/json", REQ_EXPORT_SETTINGS)
        if (isLocked) askNewPassword(R.string.choose_file) { password ->
            backupPassword = password
            chooseFile()
        } else chooseFile()
    }
}

/** Asks what goes with the settings, starting from [choices], and which pinned clips; [confirm] says what comes after. */
internal fun SettingsActivity.askWhatToInclude(choices: BooleanArray, confirm: Int, onChosen: (BooleanArray) -> Unit) {
    val pinned = ClipboardHistory.entries(this).filter { it.pinned }
    val names = BACKUP_CHOICES.map { getString(it.title) }
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.also_include))
        .setMultiChoiceItems((if (pinned.isEmpty()) names.dropLast(1) else names).toTypedArray(), choices) { _, which, isChecked -> choices[which] = isChecked }
        .setPositiveButton(getString(R.string.enter_next)) { _, _ ->
            if (choices[3] && pinned.isNotEmpty()) askClipsToExport(pinned, confirm) { onChosen(choices) } else onChosen(choices)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

internal fun SettingsActivity.exportSettingsTo(uri: Uri) {
    if (!BackupSettings.BACKUP_LOCKED.get(this)) return writeBackup(uri, null)
    // Gone if the screen was rebuilt behind the file picker: better asked again than written on the disk.
    val password = backupPassword ?: return askNewPassword(R.string.export_settings) { writeBackup(uri, it) }
    backupPassword = null
    writeBackup(uri, password)
}

private fun SettingsActivity.writeBackup(uri: Uri, password: String?) {
    val (withWords, withDictionaries, withLearned, withClips) = backupChoices.toList()
    inBackground({
        val backup = SettingsBackup.export(this, withWords, withDictionaries, withLearned, withClips)
        val written = if (password == null) backup else BackupLock.lock(backup, BackupLock.Key.of(password))
        contentResolver.openOutputStream(uri, OVERWRITE)?.use { it.write(written.toByteArray()) }
    }) { noticeSaved(it != null, getString(R.string.settings_exported)) }
}
