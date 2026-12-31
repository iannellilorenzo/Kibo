package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.Intent
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.whatsapp.WhatsAppImportActivity
import com.iannox.kibo.stickers.whatsapp.WhatsAppPack
import com.iannox.kibo.stickers.whatsapp.WhatsAppPackActivity
import com.iannox.kibo.stickers.whatsapp.WhatsAppPacks
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.withButton

/** The stickers to take from WhatsApp, and the packs made for it, to change, take away and make more of. */
internal class WhatsAppSection(private val activity: SettingsActivity) {
    private val content = activity.column()
    val packs: View = activity.titledSection(R.string.wa_packs, R.string.wa_packs_desc, content, topDp = 0)
    val import: View = activity.titledSection(
        R.string.wa_import, R.string.wa_import_desc, activity.actionButton(activity.getString(R.string.wa_import_button), accent = false, ::startImport), topDp = 0
    )

    init {
        refresh()
    }

    fun refresh(): Unit = with(activity) {
        content.removeAllViews()
        for (pack in WhatsAppPacks.all(this)) content.addView(packRow(pack))
        content.addView(actionButton(getString(R.string.wa_pack_new), accent = false) {
            when {
                !hasWhatsApp() -> Unit
                Stickers.files(this).isEmpty() -> showNotice(getString(R.string.no_stickers_yet), NoticeTone.INFO)
                else -> startActivity(Intent(this, WhatsAppPackActivity::class.java))
            }
        })
    }

    private fun startImport() {
        if (hasWhatsApp()) activity.startActivity(Intent(activity, WhatsAppImportActivity::class.java))
    }

    /** Tells the user if not. */
    private fun hasWhatsApp(): Boolean = with(activity) {
        val has = WhatsAppPacks.installed(this).isNotEmpty()
        if (!has) showNotice(getString(R.string.wa_missing), NoticeTone.INFO)
        has
    }

    private fun packRow(pack: WhatsAppPack) = with(activity) {
        withButton(column {
            addView(rowTitle(pack.name))
            addView(rowSubtitle(resources.getQuantityString(R.plurals.pack_stickers, pack.items.size, pack.items.size)))
            layoutParams = stretched()
        }, row {
            addView(smallButton(getString(R.string.change)) {
                startActivity(Intent(this@with, WhatsAppPackActivity::class.java).putExtra(WhatsAppPackActivity.EXTRA_PACK, pack.id))
            })
            addView(smallButton(getString(R.string.delete)) { confirmDelete(pack) }.margins { marginStart = dp(8) })
        }).apply { setPadding(0, 0, 0, dp(12)) }
    }

    private fun confirmDelete(pack: WhatsAppPack) = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.wa_pack_delete, pack.name))
            .setMessage(getString(R.string.wa_pack_delete_desc))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                inBackground({ WhatsAppPacks.delete(this, pack.id) }) { refresh() }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }
}
