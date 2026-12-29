package com.iannox.kibo.clipboard

import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_NORMAL
import com.iannox.kibo.keyboard.PasteCopied
import com.iannox.kibo.keyboard.PasteImage
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.PanelSearch
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.tapTo
import com.iannox.kibo.pictures.JoinActivity
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.wrapped

/**
 * The clipboard history in place of the keys: tap a clip to paste it, swipe it away to delete it,
 * hold it for what else can be done with it. The list follows clips as they arrive and expire, and
 * each of the [ClipFolders] has one of its own. Its search ([Panel.CLIPBOARD_SEARCH]) goes over the
 * texts of all of them.
 */
internal class ClipboardPanel(
    private val host: PanelHost,
    private val store: ClipStore
) : ClipPanelTop.Actions, ClipCardMenu.Actions {
    private val context = host.view.context
    private val palette get() = host.palette
    private val handler = Handler(Looper.getMainLooper())
    private val look = ClipLook(host)
    private val content = ClipCardContent(host, look)
    private val menu = ClipCardMenu(host, look, this)
    private fun dp(value: Int) = context.dp(value)

    val search = PanelSearch(host, Panel.CLIPBOARD, R.string.search_clipboard, R.string.back_to_clipboard, ::addResults)

    /** Kept while the panel is open: the list is built again every few seconds. */
    private val pieces = HashMap<Long, List<String>>()

    private var expandedId: Long? = null
    private var question = ClipCardMenu.Question.WHAT_TO_DO
    /** Whether what the open card asks is new, and still has to be scrolled to. */
    private var justAsked = false
    private var list: LinearLayout? = null

    private var top: ClipPanelTop? = null
    private var folder = ClipFolders.NONE
    private var folders = emptyList<ClipFolder>()

    /** Null while a tap pastes a clip. */
    private var picking: ClipPicking? = null
    /** Whether it waits for an answer before it deletes them all. */
    private var clearing = false

    /** Null while the pinned clips can not be moved. */
    private var drag: ClipDrag? = null

    // Rebuilding the list under a finger cancels its swipe or long-press, so refreshes wait for the lift.
    private var cardTouched = false
    private var refreshDeferred = false

    // Remaining times count down on screen even when no clip arrives or expires.
    private val expiryTicker = object : Runnable {
        override fun run() {
            if (list == null) return
            refresh()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val forgetDeleted = Runnable {
        store.forgetDeleted()
        showTop()
    }

    /** Stops the countdown; the list stays, so a refresh from the service still lands. */
    fun stopTicker() = handler.removeCallbacks(expiryTicker)

    /** Off screen: the next opening starts with every card collapsed. */
    fun onClosed() {
        collapse()
        folder = ClipFolders.NONE
        picking = null
        clearing = false
        pieces.clear()
        handler.removeCallbacks(forgetDeleted)
        store.forgetDeleted()
    }

    private fun collapse() {
        expandedId = null
        question = ClipCardMenu.Question.WHAT_TO_DO
    }

    override fun close() {
        collapse()
        refresh()
    }

    /** The keyboard is about to drop its views: forget the list they held. */
    fun detach() {
        stopTicker()
        list = null
        top = null
    }

    fun build(totalHeightPx: Int): View {
        val clips = context.column()
        val top = ClipPanelTop(host, look, this)
        list = clips
        this.top = top
        folders = ClipFolders.all(context)
        showTop()
        populate(clips)
        stopTicker()
        handler.postDelayed(expiryTicker, TICK_MS)
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(top.view)
            addView(ScrollView(context).apply { addView(clips) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
    }

    private fun showTop() {
        top?.show(folder, folders, picking, store.restorable, clearing)
    }

    override fun pick(several: Boolean) {
        if (several) collapse()
        clearing = false
        picking = if (several) ClipPicking() else null
        showTop()
        refresh()
    }

    override fun search() {
        search.start()
        host.switchTo(Panel.CLIPBOARD_SEARCH)
    }

    override fun clear(asked: Boolean) {
        clearing = !asked && ClipboardSettings.CLIP_CLEAR_CONFIRM.get(context) && saved().any { !it.pinned }
        if (clearing) return showTop()
        change {
            store.clearUnpinned()
            offerUndo()
        }
    }

    override fun keepAll() {
        clearing = false
        showTop()
    }

    /** Whatever else is deleted meanwhile comes back with it, and gives more time. */
    private fun offerUndo() {
        handler.removeCallbacks(forgetDeleted)
        handler.postDelayed(forgetDeleted, ClipboardSettings.CLIP_UNDO_SECONDS.get(context) * 1000L)
        showTop()
    }

    override fun undoDelete() {
        handler.removeCallbacks(forgetDeleted)
        change(store::restoreDeleted)
        showTop()
    }

    override fun open(folder: Int) {
        collapse()
        clearing = false
        this.folder = folder
        showTop()
        refresh()
    }

    override fun pin(clip: Long) = store.togglePin(clip)

    override fun delete(clip: Long) {
        store.delete(clip)
        offerUndo()
    }

    /** Asks what [folder] is like, or a new one that [clip] goes in. */
    override fun askFolder(folder: Int, clip: Long?) = ClipFolderActivity.open(context, folder, clip)

    fun refresh() {
        search.refresh()
        if (cardTouched) {
            refreshDeferred = true
            return
        }
        val list = list ?: return
        val now = ClipFolders.all(context)
        if (now != folders) {
            folders = now
            if (now.none { it.id == folder }) folder = ClipFolders.NONE
            showTop()
        }
        populate(list)
    }

    /** Lets the list change again, and drops what waited for it: a refresh follows anyway. */
    private fun unfreeze() {
        cardTouched = false
        refreshDeferred = false
    }

    private fun releaseCard() {
        val refreshNow = refreshDeferred
        unfreeze()
        // Posted: a CANCEL can arrive from inside removeAllViews, mid-rebuild.
        if (refreshNow) handler.post { refresh() }
    }

    /** For the buttons that change the clips: the open card closes, and the list shows the change. */
    override fun change(change: () -> Unit) {
        collapse()
        change()
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        refresh()
    }

    private fun toggleActions(entry: ClipboardHistory.Entry) {
        val opens = expandedId != entry.id
        collapse()
        if (opens) ask(entry, ClipCardMenu.Question.WHAT_TO_DO) else refresh()
    }

    override fun ask(clip: ClipboardHistory.Entry, question: ClipCardMenu.Question) {
        expandedId = clip.id
        this.question = question
        justAsked = true
        refresh()
    }

    private fun folderOf(entry: ClipboardHistory.Entry) = folders.find { it.id == entry.folder }

    private fun populate(clips: LinearLayout) {
        clips.removeAllViews()
        if (folder == ClipFolders.NONE && Screenshots.needAccess(context)) clips.addView(createPhotoAccess())

        val entries = saved().filter { (folderOf(it)?.id ?: ClipFolders.NONE) == folder }
        if (entries.isEmpty()) clips.addView(createEmptyLabel())
        val moves = picking == null && ClipboardSettings.CLIP_DRAG.get(context) && entries.count { it.pinned } > 1
        drag = if (moves) ClipDrag(clips, ::arrange) else null
        for (pair in entries.chunked(2)) {
            clips.addView(LinearLayout(context).apply {
                layoutParams = fullWidth().apply { bottomMargin = dp(6) }
                addView(createCard(pair[0]), stretched().apply { marginEnd = dp(3) })
                // An odd clip out keeps to its half of the row.
                addView(pair.getOrNull(1)?.let(::createCard) ?: View(context), stretched().apply { marginStart = dp(3) })
            })
        }
    }

    private fun arrange(clips: List<Long>) {
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        ClipboardHistory.arrange(context, clips)
        unfreeze()
        // Posted: the card let go still has to see its finger leave.
        handler.post(::refresh)
    }

    private fun saved() = orNull(store::entries).orEmpty()

    private fun addResults(results: LinearLayout, query: String) {
        val found = ClipSearch.find(saved(), query)
        for (entry in found) {
            results.addView(look.piece(ClipSearch.excerpt(entry.text, query), palette.keyBg).apply {
                maxWidth = dp(220)
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = context.getString(R.string.paste_copied, text)
                setOnClickListener { paste(entry, this) }
            }, wrapped(MATCH).apply { marginEnd = dp(6) })
        }
        if (found.isEmpty()) {
            results.addView(context.textView(context.getString(R.string.no_clip_found), 14f, color = palette.barText) {
                setFittingTextSize(14f)
                gravity = Gravity.CENTER_VERTICAL
                alpha = 0.6f
            }, wrapped(MATCH))
        }
    }

    private fun createPhotoAccess() = context.row {
        layoutParams = fullWidth().apply { bottomMargin = dp(6) }
        addView(look.button(context.getString(R.string.allow_photo_access), STYLE_ENTER, 12f, 12) {
            SettingsActivity.open(context, askPhotoAccess = true)
        }.apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }, stretched().apply { marginEnd = dp(6) })
        addView(look.button("✕", STYLE_ACTION, 13f, 8) {
            change { ClipboardSettings.CLIPBOARD_SCREENSHOTS.set(context, false) }
        }.apply { contentDescription = context.getString(R.string.no_screenshots) }, LinearLayout.LayoutParams(dp(40), MATCH))
    }

    private fun createEmptyLabel(): View {
        val reason = when {
            folder != ClipFolders.NONE -> R.string.clip_folder_empty
            Incognito.isOn(context) -> R.string.clipboard_incognito
            else -> R.string.clipboard_empty
        }
        return context.textView(context.getString(reason), 14f, color = palette.barText) {
            gravity = Gravity.CENTER
            alpha = 0.6f
            setPadding(dp(12), dp(28), dp(12), dp(28))
        }
    }

    /** For a picture, those of the code in it and then all it says, which shows nowhere else. */
    private fun piecesOf(entry: ClipboardHistory.Entry): List<String> = pieces.getOrPut(entry.id) {
        val text = if (entry.isImage) entry.code ?: return emptyList() else entry.text
        val found = if (ClipboardSettings.CLIPBOARD_PIECES.get(context)) ClipPieces.of(text) else emptyList()
        if (entry.isImage) found + text else found
    }

    private fun createCard(entry: ClipboardHistory.Entry): View {
        val expanded = expandedId == entry.id
        val folder = folderOf(entry)
        val card = context.column {
            background = host.keyBackground(if (entry.pinned) STYLE_ACTION else STYLE_NORMAL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            val pieces = piecesOf(entry).let { if (expanded) it else it.take(PIECES_WHEN_CLOSED) }
            if (entry.isImage && entry.imageFileName != null) {
                addView(content.picture(entry, entry.imageFileName), fullWidth(dp(if (expanded) 130 else 86)))
            } else {
                addView(content.text(entry, maxLines = if (expanded) 8 else 4 - pieces.size))
            }
            for (piece in pieces) {
                addView(look.piece(piece, palette.background).apply {
                    contentDescription = context.getString(R.string.paste_copied, piece)
                    // While picking, the whole card is picked.
                    if (picking == null) followFinger(this, entry, this@column) { pasteText(piece) }
                }, fullWidth().apply { topMargin = dp(4) })
            }
            if (!entry.isImage) addView(content.footer(entry, folder), fullWidth().apply { topMargin = dp(4) })
            if (expanded) addView(menu.create(question, entry, folder, folders).also(::showOnce), fullWidth().apply { topMargin = dp(8) })
        }
        if (entry.pinned) drag?.add(entry.id, card)
        picking?.let { letPick(card, entry, it) } ?: followFinger(card, entry, card) { paste(entry, card) }
        return card
    }

    /** A card low in the panel opens its [menu] out of sight. */
    private fun showOnce(menu: View) {
        if (!justAsked) return
        justAsked = false
        menu.post { menu.requestRectangleOnScreen(Rect(0, 0, menu.width, menu.height + dp(8))) }
    }

    private fun letPick(card: LinearLayout, entry: ClipboardHistory.Entry, picking: ClipPicking) {
        if (!picking.takes(entry)) {
            card.alpha = 0.35f
            return
        }
        val place = picking.ids.indexOf(entry.id)
        if (place != -1) {
            card.addView(content.place(place + 1), 0, LinearLayout.LayoutParams(dp(24), dp(24)).apply { bottomMargin = dp(4) })
        }
        card.isSelected = place != -1
        card.onTap(host) {
            if (!picking.toggle(entry)) return@onTap host.haptic(HapticFeedbackConstants.REJECT)
            showTop()
            refresh()
        }
    }

    /** Whatever part of its [card] a finger lands on, a clip is held and thrown away as one; a tap is for [touched] alone. */
    private fun followFinger(touched: View, entry: ClipboardHistory.Entry, card: View, onTap: () -> Unit) {
        // For screen readers, whose taps are no touches; the touch listener below handles fingers.
        touched.setOnClickListener { onTap() }
        touched.setOnLongClickListener {
            toggleActions(entry)
            true
        }
        touched.setOnTouchListener(ClipGestures(card, object : ClipGestures.Listener {
            override fun onTouched() {
                cardTouched = true
            }
            override fun onReleased() = releaseCard()
            override fun onTap() = onTap()
            override fun onHeld() = host.haptic(HapticFeedbackConstants.LONG_PRESS)
            override fun onAsked() {
                unfreeze()
                toggleActions(entry)
            }
            // The list stays frozen until the card is out of sight.
            override fun onThrown(): Boolean {
                val goes = !ClipboardHistory.isForever(context, entry)
                host.haptic(if (goes) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.REJECT)
                if (!goes) handler.post { ask(entry, ClipCardMenu.Question.WHETHER_TO_DELETE) }
                return goes
            }
            override fun onGone() {
                if (expandedId == entry.id) collapse()
                unfreeze()
                delete(entry.id)
                refresh()
            }
        }, drag.takeIf { entry.pinned }))
    }

    private fun paste(entry: ClipboardHistory.Entry, card: View) {
        val pasted = host.perform(
            if (entry.isImage && entry.imageFileName != null) PasteImage(entry.imageFileName) else PasteCopied(entry.text)
        )
        if (!pasted && entry.isImage) {
            // The panel stays open on the tile, so the user can pick text instead.
            host.haptic(HapticFeedbackConstants.REJECT)
            host.tooltip.flash(card, context.getString(R.string.images_not_accepted), 2500L)
            return
        }
        if (pasted) host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        host.switchTo(Panel.NONE)
    }

    /** Those that expired meanwhile are left out. */
    override fun pasteTogether(clips: List<Long>) {
        val texts = saved().associate { it.id to it.text }
        pasteText(clips.mapNotNull(texts::get).joinToString(ClipboardSettings.CLIPBOARD_JOINTS[ClipboardSettings.CLIPBOARD_JOINT.get(context)]))
    }

    override fun join(clips: List<Long>) {
        val names = saved().associate { it.id to it.imageFileName }
        pick(several = false)
        context.startActivity(
            Intent(context, JoinActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(JoinActivity.EXTRA_PICTURES, clips.mapNotNull(names::get).toTypedArray())
        )
    }

    private fun pasteText(text: String) {
        host.perform(PasteCopied(text))
        host.tapTo(Panel.NONE)
    }

    private companion object {
        const val TICK_MS = 15_000L
        const val PIECES_WHEN_CLOSED = 2
    }
}
