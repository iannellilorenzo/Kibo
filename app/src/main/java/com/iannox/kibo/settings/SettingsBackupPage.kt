package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.text.format.Formatter
import android.view.View
import android.widget.CheckBox
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_SETTINGS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_SETTINGS
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.prefs.SettingsCopy
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.checkBox
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.titledSection

/**
 * What a backup carries besides the settings, unless the user chooses otherwise. Not what Kibo learned nor the pinned clips:
 * they are what the user wrote or keeps, which they may not want in a file they pass around.
 */
internal val DEFAULT_BACKUP_CHOICES = setOf(Part.PERSONAL_WORDS, Part.DICTIONARIES, Part.PICTURES, Part.FONTS)

// Stored by their place: a new one goes last.
private val BACKUP_CHOICES = Part.entries - Part.SETTINGS

/** What the automatic backup asks about: the stickers have copies of their own there. */
internal val AUTO_BACKUP_CHOICES = BACKUP_CHOICES - Part.STICKERS

internal fun storedBackupChoices(choices: Set<Part>) = BACKUP_CHOICES.joinToString("") { if (it in choices) "1" else "0" }

/** A part that came after they were [stored] is as it is for who never chose. */
internal fun backupChoicesFrom(stored: String): Set<Part> = BACKUP_CHOICES.filterIndexedTo(LinkedHashSet()) { i, part ->
    stored.getOrNull(i)?.let { it == '1' } ?: (part in DEFAULT_BACKUP_CHOICES)
}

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
    // Those chosen the last time are the ones to go again.
    val hasClips = ClipboardHistory.entries(this).any { it.pinned && it.inBackup }
    val choices = DEFAULT_BACKUP_CHOICES + listOfNotNull(Part.STICKERS, Part.CLIPS.takeIf { hasClips })
    val isLocked = BackupSettings.BACKUP_LOCKED.get(this)
    askWhatToInclude(R.string.export_what, BACKUP_CHOICES, choices, if (isLocked) R.string.enter_next else R.string.choose_file) { chosen, leftOut ->
        backupChoices = chosen
        backupLeftOut = leftOut
        fun chooseFile() = createFile("kibo_settings.json", "application/json", REQ_EXPORT_SETTINGS)
        if (isLocked) askNewPassword(R.string.choose_file) { password ->
            backupPassword = password
            chooseFile()
        } else chooseFile()
    }
}

/**
 * Asks which of [all] go with the settings, starting from [choices], and which pinned clips; [confirm] says what comes after.
 * Also which things of each part stay out, starting from [leftOut]: [onChosen] gets them as [SettingsBackup.export] wants them.
 */
internal fun SettingsActivity.askWhatToInclude(
    title: Int, all: List<Part>, choices: Set<Part>, confirm: Int, leftOut: Map<Part, Set<String>> = emptyMap(),
    onChosen: (Set<Part>, Map<Part, Set<String>>) -> Unit
) {
    val pinned = ClipboardHistory.entries(this).filter { it.pinned }
    val parts = if (pinned.isEmpty()) all - Part.CLIPS else all
    val chosen = choices.toMutableSet()
    val total = rowSubtitle(getString(R.string.backup_size_counting))
    var sizes: Map<Part, Int>? = null
    var notes = emptyMap<Part, String>()
    lateinit var boxes: Map<Part, CheckBox>
    lateinit var stickers: StickerBackupChoice
    val itemChoice = ItemChoice.toExport(this, leftOut) { stickers.foldersLeftOut }
    val settings = rowTitle(getString(Part.SETTINGS.title))
    val buttons = HashMap<Part, View>()
    fun hasClips() = Part.CLIPS in chosen && pinned.isNotEmpty()
    fun showSizes() {
        stickers.view.isVisible = Part.STICKERS in chosen
        val counted = sizes?.plus(Part.STICKERS to stickers.size) ?: return
        for ((part, box) in boxes + (Part.SETTINGS to settings)) {
            val size = counted[part] ?: 0
            val out = itemChoice.leftOutText(part) { part != Part.STICKERS || stickers.isInFolders(it) }
            val details = listOfNotNull(if (size > 0) sizeInFile(size) else null, out)
            box.text = if (details.isEmpty()) getString(part.title) else getString(R.string.backup_part_size, getString(part.title), details.joinToString(", "))
            // Also with all of it left out, to take some back.
            buttons[part]?.isVisible = details.isNotEmpty() || part == Part.STICKERS && stickers.problem != null || part in notes
            notes[part]?.let { box.append("\n" + it) }
            if (part == Part.STICKERS) stickers.problem?.let { box.append("\n" + getString(it)) }
        }
        val size = sizeInFile((chosen + Part.SETTINGS).sumOf { counted[it] ?: 0 })
        total.text = getString(if (hasClips()) R.string.backup_size_and_clips else R.string.backup_size, size)
    }
    stickers = StickerBackupChoice(this, stickersOut = { itemChoice.leftOut[Part.STICKERS].orEmpty() }, onChange = ::showSizes)
    boxes = partBoxes(parts, chosen, ::showSizes)
    fun count(part: Part) {
        val out = itemChoice.leftOut[part].orEmpty()
        inBackground({ SettingsBackup.sizeOf(this, part, out) to whatHasNoRoom(part, out) }) { found ->
            if (found != null) {
                sizes = sizes?.plus(part to found.first)
                notes = if (found.second == null) notes - part else notes + (part to found.second!!)
            }
            showSizes()
        }
    }
    fun rowOf(part: Part, name: View): View {
        // Which clips go is asked later.
        if (part == Part.CLIPS) return name
        return withButton(name, R.string.export_choose, R.string.export_choose_desc, part) {
            // The stickers are counted one by one, as they are.
            itemChoice.show(part, onClose = { if (part != Part.STICKERS) count(part) }, onChange = ::showSizes)
        }.also { row -> buttons[part] = row.getChildAt(1).apply { isVisible = false } }
    }
    inBackground({
        itemChoice.lookAround()
        val counted = (parts - Part.CLIPS - Part.STICKERS + Part.SETTINGS).associateWith { SettingsBackup.sizeOf(this, it, leftOut[it].orEmpty()) }
        val noted = parts.mapNotNull { part -> whatHasNoRoom(part, leftOut[part].orEmpty())?.let { part to it } }.toMap()
        Triple(counted, noted, if (Part.STICKERS in parts) StickersBackup.sizes(this) else null)
    }) { found ->
        // Without them the choice can still be made.
        val (counted, noted, ofStickers) = found ?: return@inBackground total.setText(R.string.backup_size_unknown)
        sizes = counted
        notes = noted
        if (ofStickers != null) stickers.show(ofStickers) { sizeInFile(StickersBackup.charactersOf(it)) }
        showSizes()
    }
    val choicesInOrder: List<View> = listOf(rowOf(Part.SETTINGS, settings)) +
        boxes.flatMap { (part, box) -> listOfNotNull(rowOf(part, box), stickers.view.takeIf { part == Part.STICKERS }) }
    AlertDialog.Builder(this)
        .setTitle(getString(title))
        .setView(listOfBoxes(choicesInOrder, total.apply { setPadding(0, dp(12), 0, 0) }))
        .setPositiveButton(getString(if (Part.CLIPS in parts) R.string.enter_next else confirm)) { _, _ ->
            if (Part.STICKERS in chosen) stickers.store()
            if (hasClips()) askClipsToExport(pinned, confirm) { onChosen(chosen, itemChoice.leftOut) } else onChosen(chosen, itemChoice.leftOut)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

/** What a backup goes without for it not to be too large, for the user to know; null for nothing. Not for the main thread. */
private fun SettingsActivity.whatHasNoRoom(part: Part, leftOut: Set<String>): String? = when (part) {
    Part.FONTS -> FontsBackup.withoutRoom(this, leftOut).takeIf { it.isNotEmpty() }?.let { getString(R.string.backup_fonts_left_out, it.joinToString(", ")) }
    Part.PICTURES -> PicturesBackup.stoppedIn(this).takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.backup_motion_left_out, it, it) }
    else -> null
}

/** A box for each of [parts], which keeps [chosen] up to date and tells [onChange]. */
internal fun SettingsActivity.partBoxes(parts: Collection<Part>, chosen: MutableSet<Part>, onChange: () -> Unit = {}): Map<Part, CheckBox> =
    parts.associateWith { part ->
        checkBox(getString(part.title)).apply {
            maxLines = 6
            isChecked = part in chosen
            setOnClickListener {
                if (isChecked) chosen += part else chosen -= part
                onChange()
            }
        }
    }

/** The [name] of a [part] with a [button] after it, that says what it is for to who can not see it. */
internal fun SettingsActivity.withButton(name: View, button: Int, description: Int, part: Part, onClick: () -> Unit) = row {
    addView(name, stretched())
    addView(smallButton(getString(button), onClick).apply { contentDescription = getString(description, getString(part.title)) })
}

/** For a dialog, with what may go [below]. */
internal fun SettingsActivity.listOfBoxes(boxes: Collection<View>, below: View? = null) = ScrollView(this).apply {
    addView(column {
        setPadding(dp(20), dp(8), dp(20), 0)
        for (box in boxes) addView(box, fullWidth())
        below?.let(::addView)
    })
}

/** A locked file writes four characters for every three. */
private fun SettingsActivity.sizeInFile(characters: Int): String =
    Formatter.formatShortFileSize(this, if (BackupSettings.BACKUP_LOCKED.get(this)) characters * 4L / 3 else characters.toLong())

internal fun SettingsActivity.exportSettingsTo(uri: Uri) {
    if (!BackupSettings.BACKUP_LOCKED.get(this)) return writeBackup(uri, null)
    // Gone if the screen was rebuilt behind the file picker: better asked again than written on the disk.
    val password = backupPassword ?: return askNewPassword(R.string.export_settings) { writeBackup(uri, it) }
    backupPassword = null
    writeBackup(uri, password)
}

private fun SettingsActivity.writeBackup(uri: Uri, password: String?) {
    val choices = backupChoices
    val leftOut = backupLeftOut
    inBackground({
        val backup = SettingsBackup.export(this, choices, leftOut)
        // Before the file is opened, which empties it.
        val locked = password?.let { BackupLock.lock(backup, BackupLock.Key.of(it)) }
        contentResolver.openOutputStream(uri, OVERWRITE)?.use { if (locked == null) it.write(backup.toByteArray()) else locked.writeTo(it) }
    }) { noticeSaved(it != null, getString(R.string.settings_exported)) }
}
