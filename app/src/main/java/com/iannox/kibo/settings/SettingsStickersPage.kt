package com.iannox.kibo.settings

import android.app.AlertDialog
import android.net.Uri
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.OVERWRITE
import com.iannox.kibo.SettingsActivity.Companion.REQ_EXPORT_STICKERS
import com.iannox.kibo.SettingsActivity.Companion.REQ_IMPORT_STICKERS
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.toggleRow

internal fun SettingsActivity.createStickersCard(): SettingsCard {
    val rows = DependentRows()
    return lockableCard(
        title = R.string.page_stickers,
        body = column {
            addHeading(R.string.section_panel)
            addGroup(createStickerOrderSection())
            addGroup(choiceSection(
                R.string.clip_undo, R.string.sticker_undo_desc, StickerSettings.STICKER_UNDO_SECONDS,
                0 to R.string.clip_undo_never, 5 to R.string.clip_undo_5, 10 to R.string.clip_undo_10,
                topDp = 0
            ))
            addGroup(switchRow(R.string.sticker_sound_send, R.string.sticker_sound_send_desc, StickerSettings.STICKER_SOUND))
            addGroup(choiceSection(
                R.string.sticker_listen, R.string.sticker_listen_desc, StickerSettings.STICKER_LISTEN,
                StickerSettings.LISTEN_NEVER to R.string.sticker_listen_never,
                StickerSettings.LISTEN_ASKED to R.string.sticker_listen_asked,
                StickerSettings.LISTEN_AT_ONCE to R.string.sticker_listen_at_once,
                topDp = 0
            ))

            addHeading(R.string.section_making)
            addGroup(switchRow(R.string.sticker_text, R.string.sticker_text_desc, StickerSettings.STICKER_TEXT))
            addMore {
                addGroup(switchRow(R.string.sticker_many, R.string.sticker_many_desc, StickerSettings.STICKER_MANY))
                addGroup(choiceSection(
                    R.string.sticker_drafts, R.string.sticker_drafts_desc, StickerSettings.STICKER_DRAFTS,
                    0 to R.string.sticker_drafts_none, 1 to R.string.sticker_drafts_1, 3 to R.string.sticker_drafts_3, 5 to R.string.sticker_drafts_5,
                    topDp = 0
                ))
                addGroup(switchRow(R.string.sticker_draw, R.string.sticker_draw_desc, StickerSettings.STICKER_DRAW))
                addGroup(switchRow(R.string.sticker_share, R.string.sticker_share_desc, StickerSettings.STICKER_SHARE))
            }

            addHeading(R.string.section_while_writing)
            addSuggestionRows(this, rows)

            addHeading(R.string.whatsapp)
            val whatsApp = WhatsAppSection(this@createStickersCard).also { whatsAppSection = it }
            addGroup(whatsApp.import, switchRow(R.string.sticker_news, R.string.sticker_news_desc, StickerSettings.STICKER_NEWS))
            addGroup(whatsApp.packs)

            addHeading(R.string.section_copies)
            addGroup(createStickerBackupSection())
            addGroup(
                switchRow(R.string.sticker_projects, R.string.sticker_projects_desc, StickerSettings.STICKER_PROJECTS),
                actionButton(getString(R.string.sticker_projects_delete), accent = false) { askDeleteProjects() }
            )
        },
        group = SettingsGroup.STICKERS,
        refreshRows = rows::refresh
    )
}

private fun SettingsActivity.addSuggestionRows(page: LinearLayout, rows: DependentRows) = with(page) {
    addGroup(
        rows.ofSuggestionBar(this@addSuggestionRows, switchRow(R.string.sticker_suggestions, R.string.sticker_suggestions_desc, SuggestionSettings.STICKER_SUGGESTIONS) { rows.refresh() }),
        rows.ofSuggestionBar(this@addSuggestionRows, switchRow(R.string.sticker_by_name, R.string.sticker_by_name_desc, SuggestionSettings.STICKER_BY_NAME)) {
            SuggestionSettings.STICKER_SUGGESTIONS.get(context)
        },
        rows.ofSuggestionBar(this@addSuggestionRows, switchRow(R.string.sticker_replaces_word, R.string.sticker_replaces_word_desc, SuggestionSettings.STICKER_REPLACES_WORD)) {
            SuggestionSettings.STICKER_SUGGESTIONS.get(context)
        }
    )
}

private fun SettingsActivity.createStickerOrderSection() = choiceSection(
    R.string.sticker_order, R.string.sticker_order_desc, StickerSettings.STICKER_ORDER,
    StickerSettings.STICKERS_MOST_USED to R.string.stickers_most_used,
    StickerSettings.STICKERS_LAST_USED to R.string.stickers_last_used
)

private fun SettingsActivity.askDeleteProjects() {
    val bytes = StickerProjects.bytes(this)
    if (bytes == 0L) return showNotice(getString(R.string.sticker_projects_none), NoticeTone.INFO)
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.sticker_projects_delete))
        .setMessage(getString(R.string.sticker_projects_delete_message, Formatter.formatShortFileSize(this, bytes)))
        .setPositiveButton(getString(R.string.delete)) { _, _ -> StickerProjects.deleteAll(this) }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

private fun SettingsActivity.createStickerBackupSection() = titledSection(
    R.string.sticker_backup, R.string.sticker_backup_desc,
    actionButton(getString(R.string.export_stickers)) {
        when {
            StickerTemplates.all(this).isNotEmpty() -> askStickersToExport()
            Stickers.files(this).isEmpty() -> showNotice(getString(R.string.no_stickers_yet), NoticeTone.INFO)
            else -> createFile(STICKERS_FILE, StickerArchive.MIME, REQ_EXPORT_STICKERS)
        }
    },
    actionButton(getString(R.string.import_stickers), accent = false) { openFile(REQ_IMPORT_STICKERS) },
    topDp = 0
)

private fun SettingsActivity.askStickersToExport() {
    lateinit var photos: View
    val withTemplates = materialSwitch(StickerSettings.BACKUP_TEMPLATES.get(this)) { photos.isVisible = it }
    val withPhotos = materialSwitch(StickerSettings.BACKUP_TEMPLATE_PHOTOS.get(this)) {}
    photos = toggleRow(R.string.backup_template_photos, R.string.backup_template_photos_desc, withPhotos)
    photos.isVisible = withTemplates.isChecked
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.export_stickers))
        .setView(column {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(toggleRow(R.string.backup_templates, R.string.backup_templates_desc, withTemplates))
            addView(photos, fullWidth().apply { topMargin = dp(12) })
        })
        .setPositiveButton(getString(R.string.choose_file)) { _, _ ->
            StickerSettings.BACKUP_TEMPLATES.set(this, withTemplates.isChecked)
            StickerSettings.BACKUP_TEMPLATE_PHOTOS.set(this, withPhotos.isChecked)
            if (!withTemplates.isChecked && Stickers.files(this).isEmpty()) showNotice(getString(R.string.no_stickers_yet), NoticeTone.INFO)
            else createFile(STICKERS_FILE, StickerArchive.MIME, REQ_EXPORT_STICKERS)
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

internal fun SettingsActivity.exportStickersTo(uri: Uri) = inBackground({
    contentResolver.openOutputStream(uri, OVERWRITE)?.use { StickerArchive.writeAll(this, it) }
}) { noticeSaved(it != null, getString(R.string.stickers_exported)) }

private const val STICKERS_FILE = "kibo_stickers.zip"

internal fun SettingsActivity.importStickersFrom(uri: Uri) = inBackground({
    contentResolver.openInputStream(uri)?.use { StickerArchive.read(this, it) }
}) { result ->
    when {
        result == null || result.isEmpty ->
            showNotice(getString(R.string.no_stickers_in_file), NoticeTone.ERROR, title = getString(R.string.import_failed))
        else -> showNotice(result.tell(this), if (result.addsNothing) NoticeTone.INFO else NoticeTone.SUCCESS)
    }
}
