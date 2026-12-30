package com.iannox.kibo.settings

import com.iannox.kibo.prefs.SettingsArea

/** The backups of the settings, made by the user or by [AutoBackup]. */
internal object BackupSettings : SettingsArea() {
    /** Whether they are locked with a password. The one of a backup made by the user is asked for each time and never kept. */
    val BACKUP_LOCKED = bool("backup_locked", false, group = null)

    /** Whether the settings are kept aside before a reset or an import, see [com.iannox.kibo.prefs.SettingsCopy]. */
    val COPY_BEFORE_RESET = bool("copy_before_reset", true, group = null)

    /** Whether Kibo makes some by itself. Not on another phone, which does not have the folder they go in. */
    val AUTO_BACKUP = bool("auto_backup", false, group = null, portable = false)

    /** After how many days. */
    val AUTO_BACKUP_DAYS = int("auto_backup_days", 7, 1..30, group = null)

    /** How many it keeps: those before are deleted. */
    val AUTO_BACKUP_COPIES = int("auto_backup_copies", 5, 1..10, group = null)

    /** Whether the stickers go there too, with what is exported of the templates. */
    val AUTO_BACKUP_STICKERS = bool("auto_backup_stickers", false, group = null)

    /** Of their own: each takes as much as all the stickers. */
    val AUTO_BACKUP_STICKER_COPIES = int("auto_backup_sticker_copies", 2, 1..3, group = null)
}
