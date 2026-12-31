package com.iannox.kibo.stickers.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.pictures.pictureHeader
import com.iannox.kibo.stickers.PickGrid
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.editor.FolderChoice
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.detached
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled

/** Shows the [stickers of WhatsApp][WhatsAppStickers] the user does not have yet, and makes those they want theirs. */
class WhatsAppImportActivity : Activity() {
    private var folder: Uri? = null

    /** Null until they are looked for. */
    private var new: List<WhatsAppStickers.Found>? = null
    private var alreadyHere = 0
    private val picked = LinkedHashSet<String>()
    private var isBusy = false
    /** Those that came after this are picked at first. */
    private var pickedSince = 0L

    private val into by lazy { FolderChoice(this, StickerFolders.NONE) }
    private lateinit var add: TextView
    private lateinit var count: TextView

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        folder = WhatsAppStickers.folder(this)
        if (intent.getBooleanExtra(EXTRA_NEWS, false)) {
            // Made anew, they would all be known already.
            pickedSince = savedInstanceState?.getLong(EXTRA_NEWS) ?: WhatsAppStickers.seenUntil(this)
        }
        showContent()
        look()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(EXTRA_NEWS, pickedSince)
    }

    // The manifest keeps the screen as the phone turns or its theme changes: the padding of its bars is another.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        showContent()
    }

    private fun look() {
        val folder = folder ?: return
        isBusy = true
        showContent()
        val now = System.currentTimeMillis()
        inBackground({
            WhatsAppStickers.all(this, folder)?.let { found -> found.size to WhatsAppStickers.new(this, folder, found) }
        }) { looked ->
            // Another was picked meanwhile.
            if (folder != this.folder) return@inBackground
            isBusy = false
            picked.clear()
            if (looked == null) {
                // Gone with WhatsApp, or moved: the user can point to it again.
                this.folder = null
                showNotice(getString(R.string.wa_import_not_read), NoticeTone.ERROR)
            } else {
                val (found, new) = looked
                WhatsAppStickers.markSeen(this, now)
                this.new = new
                alreadyHere = found - new.size
                new.filter { it.at > pickedSince }.mapTo(picked) { it.id }
            }
            showContent()
        }
    }

    private fun showContent() {
        add = accentPill(getString(R.string.add), ::add)
        count = rowSubtitle("", bottomDp = 10)
        val new = new.orEmpty()
        val folder = folder
        setContentView(column {
            paintPage()
            padForSystemBarsAndKeyboard()
            addView(pictureHeader(R.string.wa_import, add))
            addView(if (folder != null && !isLooking && new.isNotEmpty()) grid(folder, new) else message(), LinearLayout.LayoutParams(MATCH, 0, 1f))
        })
        add.isVisible = new.isNotEmpty() && !isLooking
        showCount()
    }

    private val isLooking get() = isBusy && picked.isEmpty()

    private fun grid(folder: Uri, new: List<WhatsAppStickers.Found>): View {
        lateinit var grid: PickGrid
        fun pick(change: () -> Unit) {
            if (isBusy) return
            change()
            grid.refresh()
            showCount()
        }
        val header = column {
            setPadding(dp(3), dp(8), dp(3), dp(10))
            addView(count)
            evenRows(listOf(
                choiceButton(getString(R.string.clip_pick_all), picked = false) { pick { new.mapTo(picked) { it.id } } },
                choiceButton(getString(R.string.clip_pick_none), picked = false) { pick(picked::clear) },
                choiceButton(getString(R.string.wa_import_folder), picked = false) { if (!isBusy) askFolder() }
            ), perRow = 3).forEach(::addView)
            addView(rowTitle(getString(R.string.wa_import_into)).apply { setPadding(0, dp(8), 0, dp(6)) })
            addView(into.view.detached())
        }
        grid = PickGrid(this, new.map { it.id }, picked, PickGrid.thumbnails { WhatsAppStickers.read(this, folder, it) }, header) { id ->
            pick { if (!picked.remove(id)) picked += id }
        }
        return grid.view.apply { body.setPadding(dp(13), 0, dp(13), dp(16)) }
    }

    /** What to do, or why there is nothing to. */
    private fun message() = column {
        setPadding(dp(16), dp(12), dp(16), dp(16))
        val told = when {
            isBusy -> R.string.wa_import_looking
            folder == null -> R.string.wa_import_how
            alreadyHere > 0 -> R.string.stickers_all_here
            else -> R.string.wa_import_none
        }
        addView(rowSubtitle(getString(told), bottomDp = 16))
        if (!isBusy) addView(actionButton(getString(if (folder == null) R.string.wa_import_open else R.string.wa_import_folder), accent = folder == null, ::askFolder))
    }

    private fun showCount() {
        count.text = listOfNotNull(
            resources.getQuantityString(R.plurals.wa_pack_picked, picked.size, picked.size),
            if (alreadyHere > 0) resources.getQuantityString(R.plurals.wa_import_here, alreadyHere, alreadyHere) else null
        ).joinToString("\n")
        val isReady = !isBusy && picked.isNotEmpty()
        add.isEnabled = isReady
        add.alpha = if (isReady || isBusy) 1f else 0.45f
    }

    private fun askFolder() {
        val apps = WhatsAppPacks.installed(this)
        if (apps.size < 2) return askFolder(apps.firstOrNull() ?: WhatsAppPacks.APPS[0])
        AlertDialog.Builder(this)
            .setTitle(R.string.wa_import_which)
            .setItems(arrayOf(getString(R.string.whatsapp), getString(R.string.whatsapp_business))) { _, i -> askFolder(WhatsAppPacks.APPS[i]) }
            .showStyled()
    }

    private fun askFolder(app: String) = try {
        @Suppress("DEPRECATION")
        startActivityForResult(WhatsAppStickers.ask(app), REQ_FOLDER)
    } catch (_: ActivityNotFoundException) {
        showNotice(getString(R.string.wa_import_not_read), NoticeTone.ERROR)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val picked = data?.data ?: return
        if (requestCode != REQ_FOLDER || resultCode != RESULT_OK) return
        if (orNull { WhatsAppStickers.keep(this, picked) } == null) return showNotice(getString(R.string.wa_import_not_read), NoticeTone.ERROR)
        folder = picked
        new = null
        pickedSince = 0
        look()
    }

    private fun add() {
        val folder = folder ?: return
        val wanted = new.orEmpty().filter { it.id in picked }
        val into = into.picked
        isBusy = true
        showCount()
        inBackground({
            WhatsAppStickers.add(this, folder, wanted, into, isWanted = { !isFinishing }) { done ->
                runOnUiThread { add.text = getString(R.string.percent, (done * 100).toInt()) }
            }
        }, evenIfGone = true) { added ->
            val told = if (added == null || added == 0) getString(R.string.wa_import_not_added) else resources.getQuantityString(R.plurals.stickers_imported, added, added)
            Toast.makeText(applicationContext, told, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    companion object {
        /** Whether to pick only what came since the user last looked, at first. */
        const val EXTRA_NEWS = "news"
        private const val REQ_FOLDER = 1
    }
}
