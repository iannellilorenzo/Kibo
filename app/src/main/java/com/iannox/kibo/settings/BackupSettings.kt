package com.iannox.kibo.settings

import com.iannox.kibo.prefs.SettingsArea

/** The backups of the settings, made by the user or by [AutoBackup]. */
internal object BackupSettings : SettingsArea() {
    /** Whether they are locked with a password. The one of a backup made by the user is asked for each time and never kept. */
    val BACKUP_LOCKED = bool("backup_locked", false, group = null)

    /** Whether Kibo makes some by itself. Not on another phone, which does not have the folder they go in. */
    val AUTO_BACKUP = bool("auto_backup", false, group = null, portable = false)

    /** After how many days. */
    val AUTO_BACKUP_DAYS = int("auto_backup_days", 7, 1..30, group = null)

    /** How many it keeps: those before are deleted. */
    val AUTO_BACKUP_COPIES = int("auto_backup_copies", 5, 1..10, group = null)
}
