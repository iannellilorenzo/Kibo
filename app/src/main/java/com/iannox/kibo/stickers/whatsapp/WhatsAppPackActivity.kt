package com.iannox.kibo.stickers.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.pictures.pictureHeader
import com.iannox.kibo.stickers.PickGrid
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.detached
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.onTextChanged
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.wrapped

/** Has the user pick the stickers of a [WhatsAppPack], new or [made before][EXTRA_PACK], and hands it over to WhatsApp. */
class WhatsAppPackActivity : Activity() {
    private var old: WhatsAppPack? = null

    /** The one WhatsApp is asking the user about. */
    private var asked: String? = null
    private var isMaking = false
    private var folder = StickerFolders.NONE

    private lateinit var offered: List<String>
    /** Those of them with a sound. */
    private lateinit var heard: Set<String>
    private val picked = LinkedHashSet<String>()

    private lateinit var name: EditText
    private lateinit var count: TextView
    private lateinit var add: TextView
    private lateinit var sounds: View
    private val soundSwitch by lazy { materialSwitch(StickerSettings.STICKER_SOUND.get(this)) { showCount() } }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        asked = savedInstanceState?.getString(STATE_ASKED)
        old = intent.getStringExtra(EXTRA_PACK)?.let { WhatsAppPacks.find(this, it) }
        folder = StickerFolders.find(this, old?.folder ?: intent.getIntExtra(EXTRA_FOLDER, StickerFolders.NONE))?.id ?: StickerFolders.NONE
        val inFolder = Stickers.all(this, folder)
        if (old == null && folder != StickerFolders.NONE) old = WhatsAppPacks.of(this, folder, inFolder)
        val had = old?.items.orEmpty().map { it.sticker }.filter { Stickers.file(this, it).exists() }
        offered = (had + inFolder).distinct()
        heard = offered.filterTo(HashSet()) { StickerSounds.of(Stickers.file(this, it)).exists() }
        picked += had.ifEmpty { if (folder == StickerFolders.NONE) emptyList() else inFolder.take(WhatsAppPacks.SIZES.last) }
        savedInstanceState?.getStringArrayList(STATE_PICKED)?.let {
            picked.clear()
            picked += it.filter(offered::contains)
        }
        if (old == null && savedInstanceState != null) folder = savedInstanceState.getInt(STATE_FOLDER)
        // The new screen puts back what was written.
        name = writingField(R.string.wa_pack_name, old?.name ?: usualName(), R.color.key_action_bg).apply {
            id = R.id.wa_pack_name
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(WhatsAppPacks.MAX_NAME))
            onTextChanged { showCount() }
        }
        showContent()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ASKED, asked)
        outState.putStringArrayList(STATE_PICKED, ArrayList(picked))
        outState.putInt(STATE_FOLDER, folder)
    }

    // The manifest keeps the screen as the phone turns or its theme changes: the padding of its bars is another.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        showContent()
    }

    private fun showContent() {
        name.detached()
        soundSwitch.detached()
        add = accentPill(getString(if (old == null) R.string.add else R.string.wa_pack_update), ::make)
        count = rowSubtitle("", bottomDp = 10)
        sounds = toggleRow(R.string.pack_sounds, R.string.wa_pack_sounds_desc, soundSwitch).apply { setPadding(0, dp(4), 0, dp(14)) }
        setContentView(column {
            paintPage()
            padForSystemBarsAndKeyboard()
            addView(pictureHeader(R.string.wa_pack, add))
            addView(grid(), LinearLayout.LayoutParams(MATCH, 0, 1f))
        })
        showCount()
    }

    private fun grid(): View {
        val header = column {
            setPadding(dp(3), dp(8), dp(3), 0)
            addView(name, fullWidth().apply { bottomMargin = dp(12) })
            addView(sounds)
            addView(quickPicks(), fullWidth().apply { bottomMargin = dp(12) })
            addView(count)
        }
        val grid = PickGrid(this, offered, picked, PickGrid.thumbnails(this), header) { sticker ->
            when {
                isMaking || picked.remove(sticker) -> Unit
                picked.size == WhatsAppPacks.SIZES.last -> tellFull()
                else -> picked += sticker
            }
            showCount()
        }
        return grid.view.apply { body.setPadding(dp(13), 0, dp(13), dp(16)) }
    }

    /** Many at once: the most used, a whole folder, those with a sound. */
    private fun quickPicks(): View {
        val picks = row()
        fun offer(label: String, from: Int = folder, isFolder: Boolean = false, stickers: () -> List<String>) = picks.addView(choiceButton(label, picked = false) {
            if (!isMaking) pickOnly(stickers(), from)
        }.apply {
            minWidth = dp(52)
            setPadding(dp(14), 0, dp(14), 0)
            contentDescription = if (isFolder) getString(R.string.sticker_folder_name, label) else label
        }, wrapped(dp(44)).apply { marginEnd = dp(6) })
        if (offered.size <= WhatsAppPacks.SIZES.last) offer(getString(R.string.clip_pick_all)) { offered }
        else offer(getString(R.string.stickers_most_used)) {
            Stickers.all(this, StickerFolders.NONE, StickerSettings.STICKERS_MOST_USED).filter(offered::contains).take(WhatsAppPacks.SIZES.last)
        }
        // One opened for a folder has only its stickers to offer.
        val places = StickerFolders.places(this)
        val folders = offered.mapNotNullTo(HashSet()) { places[it]?.folder }
        if (folders.size > 1) for (one in StickerFolders.all(this)) if (one.id in folders) offer(one.emoji, one.id, isFolder = true) { Stickers.all(this, one.id).filter(offered::contains) }
        if (heard.isNotEmpty()) offer(getString(R.string.wa_pack_with_a_sound)) { offered.filter(heard::contains) }
        offer(getString(R.string.clip_pick_none)) { emptyList() }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(picks)
        }
    }

    /** The first of the [stickers] that fit, which go before the others for the user to see them; [from] is the folder they are all of. */
    private fun pickOnly(stickers: List<String>, from: Int) {
        if (stickers.size > WhatsAppPacks.SIZES.last) tellFull()
        picked.clear()
        picked += stickers.take(WhatsAppPacks.SIZES.last)
        offered = (picked + offered).distinct()
        if (old == null && from != folder) {
            val isUsualName = name.text.toString() == usualName()
            folder = from
            if (isUsualName) name.setText(usualName())
        }
        showContent()
    }

    private fun usualName() = getString(R.string.wa_pack_usual_name, StickerFolders.find(this, folder)?.emoji.orEmpty()).trim()

    private fun tellFull() = showNotice(getString(R.string.wa_pack_full, WhatsAppPacks.SIZES.last), NoticeTone.INFO)

    private fun showCount() {
        val withSound = picked.count(heard::contains)
        sounds.isVisible = heard.isNotEmpty()
        val moving = picked.count(WhatsAppPacks::moves)
        val lost = old?.items.orEmpty().count { it.sticker !in offered }
        val chosen = listOfNotNull(
            resources.getQuantityString(R.plurals.wa_pack_picked, picked.size, picked.size),
            if (moving > 0) resources.getQuantityString(R.plurals.wa_pack_moving, moving, moving) else null,
            if (withSound > 0 && soundSwitch.isChecked) resources.getQuantityString(R.plurals.wa_pack_with_sound, withSound, withSound) else null
        ).joinToString(" · ")
        count.text = listOfNotNull(
            chosen,
            getString(R.string.wa_pack_too_few, WhatsAppPacks.SIZES.first).takeIf { picked.size < WhatsAppPacks.SIZES.first },
            resources.getQuantityString(R.plurals.wa_pack_lost, lost, lost).takeIf { lost > 0 }
        ).joinToString("\n")
        setReady(!isMaking && picked.size >= WhatsAppPacks.SIZES.first && name.text.isNotBlank())
    }

    private fun setReady(isReady: Boolean) {
        add.isEnabled = isReady
        add.alpha = if (isReady || isMaking) 1f else 0.45f
    }

    private fun make() {
        if (WhatsAppPacks.installed(this).isEmpty()) return showNotice(getString(R.string.wa_missing), NoticeTone.ERROR)
        if (old == null && WhatsAppPacks.all(this).size >= WhatsAppPacks.MOST) {
            return showNotice(getString(R.string.wa_pack_most, WhatsAppPacks.MOST), NoticeTone.ERROR)
        }
        isMaking = true
        setReady(false)
        val old = old
        val name = name.text.toString()
        val stickers = offered.filter(picked::contains)
        val emoji = StickerFolders.find(this, folder)?.emoji ?: USUAL_EMOJI
        val withSounds = soundSwitch.isChecked
        inBackground({
            WhatsAppPacks.make(this, old, name, folder, stickers, emoji, withSounds, isWanted = { !isFinishing }) { done ->
                runOnUiThread { if (isMaking) add.text = getString(R.string.percent, (done * 100).toInt()) }
            }?.let { it to WhatsAppPacks.isAdded(this, it) }
        }) { made ->
            isMaking = false
            add.text = getString(if (old == null) R.string.add else R.string.wa_pack_update)
            showCount()
            if (isFinishing) return@inBackground
            val (pack, isAdded) = made ?: return@inBackground showNotice(getString(R.string.wa_pack_not_made), NoticeTone.ERROR)
            this.old = pack
            if (isAdded) {
                WhatsAppPackProvider.tellChanged(this, pack)
                return@inBackground leave(R.string.wa_pack_updated)
            }
            hand(pack, isNew = old == null)
        }
    }

    /** To WhatsApp, which shows it and asks whether to add it. */
    private fun hand(pack: WhatsAppPack, isNew: Boolean) {
        val apps = WhatsAppPacks.installed(this)
        val ask = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
            .putExtra("sticker_pack_id", pack.id)
            .putExtra("sticker_pack_authority", WhatsAppPackProvider.authority(this))
            .putExtra("sticker_pack_name", pack.name)
        asked = pack.id.takeIf { isNew }.orEmpty()
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(if (apps.size == 1) ask.setPackage(apps[0]) else Intent.createChooser(ask, getString(R.string.wa_pack)), REQ_ADD)
        } catch (_: ActivityNotFoundException) {
            onRefused(getString(R.string.wa_too_old))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_ADD) return
        if (resultCode == RESULT_OK) return leave(R.string.wa_pack_added)
        onRefused(data?.getStringExtra("validation_error")?.let { getString(R.string.wa_pack_refused, it) })
    }

    /** By the user, or by WhatsApp for some [reason]: one just made is of no use to anybody. */
    private fun onRefused(reason: String?) {
        val made = asked?.takeIf { it.isNotEmpty() }?.let { WhatsAppPacks.find(this, it) }
        asked = null
        if (made != null) {
            if (old?.id == made.id) old = null
            inBackground({
                WhatsAppPacks.isAdded(this, made).also { if (!it) WhatsAppPacks.delete(this, made.id) }
            }, evenIfGone = true) { isAdded ->
                if (isAdded == true) return@inBackground leave(R.string.wa_pack_added)
                if (isDestroyed) return@inBackground
                add.text = getString(R.string.add)
                showCount()
            }
        }
        if (reason != null) AlertDialog.Builder(this).setTitle(R.string.wa_pack_not_added).setMessage(reason).setPositiveButton(R.string.close, null).showStyled()
    }

    private fun leave(told: Int) {
        Toast.makeText(this, getString(told), Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        /** The number of the [folder][com.iannox.kibo.stickers.StickerFolder] to take the stickers from; without one, all of them. */
        const val EXTRA_FOLDER = "folder"

        /** The [id][WhatsAppPack.id] of the one to change. */
        const val EXTRA_PACK = "pack"
        private const val REQ_ADD = 1
        private const val STATE_ASKED = "asked"
        private const val STATE_PICKED = "picked"
        private const val STATE_FOLDER = "folder"
        private const val USUAL_EMOJI = "\uD83D\uDE42"
    }
}
