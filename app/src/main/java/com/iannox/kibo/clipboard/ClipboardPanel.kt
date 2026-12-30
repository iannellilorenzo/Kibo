package com.iannox.kibo.clipboard

import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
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
import com.iannox.kibo.ui.CardDrag
import com.iannox.kibo.ui.CardGestures
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.square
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
) : ClipPanelBars.Actions, ClipCardMenu.Actions {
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
    /** The clips the list was last built from. */
    private var shown = emptyList<ClipboardHistory.Entry>()

    /** What the list still lacks, top to bottom: with many clips the first ones are there at once, and the others follow. */
    private val toCome = ArrayDeque<() -> Unit>()
    /** How much of the list is there. Built again it starts from as much, or it would lose its place. */
    private var added = 0
    private val addMore = object : Runnable {
        override fun run() {
            addRows(ROWS_PER_FRAME)
            if (toCome.isNotEmpty()) list?.postOnAnimation(this)
        }
    }

    private fun addRows(count: Int) = repeat(count) {
        toCome.removeFirstOrNull()?.invoke() ?: return
        added++
    }

    private var bars: ClipPanelBars? = null
    private var notice: ClipPanelNotice? = null
    /** Null while the panel is closed. */
    private var folder: Int? = null
    private var folders = emptyList<ClipFolder>()

    /** Null while a tap pastes a clip. */
    private var picking: ClipPicking? = null
    /** Whether it is being asked which folder the picked ones go to. */
    private var choosesFolder = false
    /** What waits for an answer before it deletes. */
    private var asked: Deletion? = null
    private enum class Deletion { ALL_COPIED, PICKED }

    /** Null while the pinned clips can not be moved. */
    private var drag: CardDrag<Long>? = null
    /** Whether the list being built has its button to pick several clips. */
    private var hasPicker = false

    // Rebuilding the list under a finger cancels its swipe or long-press, so refreshes wait for the lift.
    private var cardTouched = false
    private var refreshDeferred = false

    // Remaining times count down on screen even when no clip arrives or expires.
    private val expiryTicker = object : Runnable {
        override fun run() {
            if (list == null) return
            if (saved() == shown && ClipFolders.all(context) == folders) content.updateTimes() else refresh()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val forgetDeleted = Runnable {
        store.forgetDeleted()
        showNotice()
    }

    /** Stops the countdown; the list stays, so a refresh from the service still lands. */
    fun stopTicker() = handler.removeCallbacks(expiryTicker)

    /** Off screen: the next opening starts with every card collapsed. */
    fun onClosed() {
        collapse()
        folder = null
        added = 0
        picking = null
        choosesFolder = false
        asked = null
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
        toCome.clear()
        list = null
        bars = null
        notice = null
    }

    fun build(totalHeightPx: Int): View {
        val clips = context.column()
        val bars = ClipPanelBars(host, look, this)
        val notice = ClipPanelNotice(host, look)
        list = clips
        this.bars = bars
        this.notice = notice
        folders = ClipFolders.all(context)
        if (folder == null) folder = ClipFolders.first(context)
        showBars()
        showNotice()
        populate(clips)
        stopTicker()
        handler.postDelayed(expiryTicker, TICK_MS)
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(bars.top, fullWidth().apply { setMargins(dp(4), dp(4), dp(4), 0) })
            addView(FrameLayout(context).apply {
                addView(scrollerOf(clips), FrameLayout.LayoutParams(MATCH, MATCH))
                addView(notice.view, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            }, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
            addView(bars.bottom, fullWidth())
        }
    }

    private fun scrollerOf(clips: LinearLayout) = ScrollView(context).apply {
        addView(clips)
        setOnScrollChangeListener { _, _, _, _, _ -> content.showPicturesNear(this) }
        // Before it is drawn: laid out again, a picture kept in memory is there from the first frame.
        clips.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> content.showPicturesNear(this) }
    }

    private fun showBars() {
        val bars = bars ?: return
        picking?.let { bars.showPicking(it, folders, choosesFolder) } ?: bars.showFolders(folder ?: ClipFolders.NONE, folders)
    }

    private fun showNotice() {
        val notice = notice ?: return
        val deleted = store.restorable
        when {
            asked == Deletion.ALL_COPIED -> notice.show(context.getString(R.string.clip_clear_question), R.string.clear, ::clear, ::stopAsking)
            asked == Deletion.PICKED -> notice.show(context.getString(R.string.clip_forever_delete_picked), R.string.del, ::deletePicked, ::stopAsking)
            deleted > 0 -> notice.show(context.resources.getQuantityString(R.plurals.clips_deleted, deleted, deleted), R.string.undo, ::undoDelete) {
                handler.removeCallbacks(forgetDeleted)
                forgetDeleted.run()
            }
            else -> notice.hide()
        }
    }

    private fun stopAsking() {
        asked = null
        showNotice()
    }

    override fun pick(several: Boolean) {
        collapse()
        asked = null
        choosesFolder = false
        picking = if (several) ClipPicking() else null
        showBars()
        showNotice()
        refresh()
    }

    override fun chooseFolder(on: Boolean) {
        choosesFolder = on
        showBars()
    }

    /** Does [change] to the clips picked, and is done with them. */
    private fun changePicked(change: (picked: ClipPicking) -> Unit) {
        val picked = picking ?: return
        change(picked)
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        pick(several = false)
    }

    override fun pinPicked() = changePicked { picked ->
        // The others are where the user put them.
        ClipboardHistory.moveAll(context, picked.clips.filter { !it.pinned }.map { it.id }, ClipFolders.NONE)
    }

    override fun movePicked(folder: Int) = changePicked { ClipboardHistory.moveAll(context, it.ids, folder) }

    override fun deletePicked() {
        if (asked == null && picking?.clips.orEmpty().any { ClipboardHistory.isForever(context, it) }) {
            asked = Deletion.PICKED
            return showNotice()
        }
        changePicked { picked -> picked.ids.forEach(::delete) }
    }

    override fun search() {
        search.start()
        host.switchTo(Panel.CLIPBOARD_SEARCH)
    }

    /** Deletes all that is not pinned, once the user said yes. */
    private fun clear() {
        if (asked == null && ClipboardSettings.CLIP_CLEAR_CONFIRM.get(context)) {
            asked = Deletion.ALL_COPIED
            return showNotice()
        }
        asked = null
        change {
            store.clearUnpinned()
            offerUndo()
        }
    }

    /** Whatever else is deleted meanwhile comes back with it, and gives more time. */
    private fun offerUndo() {
        handler.removeCallbacks(forgetDeleted)
        handler.postDelayed(forgetDeleted, ClipboardSettings.CLIP_UNDO_SECONDS.get(context) * 1000L)
        showNotice()
    }

    private fun undoDelete() {
        handler.removeCallbacks(forgetDeleted)
        change(store::restoreDeleted)
        showNotice()
    }

    override fun open(folder: Int) {
        collapse()
        stopAsking()
        this.folder = folder
        ClipFolders.onOpened(context, folder)
        added = 0
        (list?.parent as? ScrollView)?.scrollTo(0, 0)
        showBars()
        refresh()
    }

    override fun pin(clip: Long) = store.togglePin(clip)

    override fun delete(clip: Long) {
        store.delete(clip)
        offerUndo()
    }

    override fun askFolder(folder: Int, clips: List<Long>) {
        if (picking != null) pick(several = false)
        ClipFolderActivity.open(context, folder, clips)
    }

    override fun arrangeFolders(folders: List<Int>) {
        ClipFolders.arrange(context, folders)
        refresh()
    }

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
            if (folder != null && now.none { it.id == folder }) folder = ClipFolders.NONE
            showBars()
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
        clips.removeCallbacks(addMore)
        clips.removeAllViews()
        toCome.clear()
        content.forgetCards()
        hasPicker = false
        val inFolder = folders.find { it.id == folder }
        if (inFolder == null && Screenshots.needAccess(context)) clips.addView(createPhotoAccess())

        val all = saved()
        shown = all
        picking?.let {
            it.keepOnly(all)
            showBars()
        }
        val entries = all.filter { folderOf(it) == inFolder }
        val moves = picking == null && ClipboardSettings.CLIP_DRAG.get(context) && entries.count { it.pinned } > 1
        drag = if (moves) CardDrag(clips, onMoved = ::arrange) else null
        if (inFolder != null) {
            val count = context.resources.getQuantityString(R.plurals.clips_count, entries.size, entries.size)
            val title = if (inFolder.keepsForever) "$count · ${context.getString(R.string.clip_forever)}" else count
            addSection(clips, title, entries, R.string.clip_folder_change) { askFolder(inFolder.id) }
        } else {
            val (pinned, copied) = entries.partition { it.pinned }
            val first = ClipboardSettings.CLIP_COPIED_FIRST.get(context)
            fun addCopied() {
                if (copied.isNotEmpty()) addSection(clips, context.getString(R.string.clips_copied), copied, R.string.clear, ::clear)
            }
            if (first) addCopied()
            if (pinned.isNotEmpty()) addSection(clips, context.getString(R.string.clips_pinned), pinned)
            if (!first) addCopied()
        }
        if (entries.isEmpty()) toCome += { clips.addView(createEmptyLabel()) }
        else if (picking == null) toCome += { clips.addView(hint(R.string.clipboard_hint, topDp = 6)) }
        val atOnce = maxOf(added, ROWS_AT_ONCE)
        added = 0
        addRows(atOnce)
        if (toCome.isNotEmpty()) clips.postOnAnimation(addMore)
    }

    private fun addSection(clips: LinearLayout, title: String, entries: List<ClipboardHistory.Entry>, action: Int? = null, onAction: () -> Unit = {}) {
        toCome += { clips.addView(createHeader(title, entries, action, onAction)) }
        for (some in entries.chunked(columns())) toCome += { addRow(clips, some) }
    }

    private fun createHeader(title: String, entries: List<ClipboardHistory.Entry>, action: Int?, onAction: () -> Unit): View {
        val picking = picking
        return context.row {
            layoutParams = fullWidth(dp(32)).apply { setMargins(0, dp(2), 0, dp(6)) }
            addView(look.boldText(title, 12.5f).apply {
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(palette.barText)
                alpha = 0.75f
                isAccessibilityHeading = true
            }, stretched(MATCH).apply { marginStart = dp(6) })
            // Above all of them, for whatever is in the panel.
            if (picking == null && !hasPicker) {
                hasPicker = true
                addView(look.icon(R.drawable.ic_clip_several, R.string.clip_pick_several) { pick(several = true) }, LinearLayout.LayoutParams(dp(44), MATCH))
            }
            val button = when {
                picking != null && entries.isNotEmpty() -> look.button(context.getString(if (picking.hasAll(entries)) R.string.clip_pick_none else R.string.clip_pick_all), STYLE_ACTION, 12f, 12) {
                    picking.toggleAll(entries)
                    refresh()
                }
                picking == null && action != null -> look.button(context.getString(action), STYLE_ACTION, 12f, 12, onAction)
                else -> return@row
            }
            addView(button, wrapped(dp(32)))
        }
    }

    private fun addRow(clips: LinearLayout, some: List<ClipboardHistory.Entry>) {
        val columns = columns()
        clips.addView(LinearLayout(context).apply {
            isBaselineAligned = false
            layoutParams = fullWidth().apply { bottomMargin = dp(6) }
            // Clips out of a full row keep to their part of it.
            for (i in 0 until columns) {
                addView(some.getOrNull(i)?.let(::createCard) ?: View(context), stretched(MATCH).apply { if (i > 0) marginStart = dp(6) })
            }
        })
        some.find { it.id == expandedId && picking == null }?.let { clips.addView(createMenu(it).also(::showOnce), fullWidth().apply { bottomMargin = dp(6) }) }
    }

    private val isList get() = ClipboardSettings.CLIP_VIEW.get(context) == ClipboardSettings.VIEW_LIST

    private fun columns() = if (isList) 1 else (host.panelWidth / dp(COLUMN_DP)).coerceIn(2, 4)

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
            results.addView(look.piece(listOfNotNull(entry.name, ClipSearch.excerpt(entry.text, query).ifEmpty { null }).joinToString(": "), palette.keyBg).apply {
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
        setPadding(dp(6), 0, 0, 0)
        addView(context.textView(context.getString(R.string.screenshots_here), 12f, color = palette.barText) { alpha = 0.8f }, stretched().apply { marginEnd = dp(8) })
        addView(look.button(context.getString(R.string.allow), STYLE_ACTION, 12f, 12) {
            SettingsActivity.open(context, askPhotoAccess = true)
        }.apply { contentDescription = context.getString(R.string.allow_photos) }, wrapped(dp(32)))
        addView(look.icon(R.drawable.ic_set_close, R.string.no_screenshots) {
            change { ClipboardSettings.CLIPBOARD_SCREENSHOTS.set(context, false) }
        }, square(dp(36)))
    }

    private fun createEmptyLabel(): View = hint(
        when {
            folder != ClipFolders.NONE -> R.string.clip_folder_empty
            Incognito.isOn(context) -> R.string.clipboard_incognito
            else -> R.string.clipboard_empty
        },
        topDp = 28
    )

    private fun hint(text: Int, topDp: Int) = context.textView(context.getString(text), if (topDp > 10) 14f else 12f, color = palette.barText) {
        gravity = Gravity.CENTER
        alpha = 0.6f
        setPadding(dp(12), dp(topDp), dp(12), dp(topDp + 6))
    }

    /** For a picture, those of the code in it and then all it says, which shows nowhere else. */
    private fun piecesOf(entry: ClipboardHistory.Entry): List<String> = pieces.getOrPut(entry.id) {
        val text = if (entry.isImage) entry.code ?: return emptyList() else entry.text
        val found = if (ClipboardSettings.CLIPBOARD_PIECES.get(context)) ClipPieces.of(text) else emptyList()
        if (entry.isImage) found + text else found
    }

    private fun createCard(entry: ClipboardHistory.Entry): View {
        val card = context.column {
            background = host.keyBackground(STYLE_NORMAL)
            // While picking, its place takes the corner: words keep out of it.
            setPadding(dp(10), dp(8), dp(if (picking == null || entry.isImage) 10 else 34), dp(8))
            if (expandedId == entry.id) foreground = outline()
            val pieces = piecesOf(entry).take(shownPieces)
            entry.name?.let { addView(content.name(it), fullWidth()) }
            when {
                entry.isImage && entry.imageFileName != null -> addView(content.picture(entry, entry.imageFileName), fullWidth(dp(if (isList) 110 else 86)))
                isList -> addView(context.row {
                    addView(content.text(entry, maxLines = if (expandedId == entry.id) ClipCardMenu.MAX_LINES else 2), stretched().apply { marginEnd = dp(8) })
                    addView(content.time(entry))
                }, fullWidth())
                // As tall as the card beside it, with the time at the bottom.
                else -> addView(content.text(entry, maxLines = (4 - pieces.size - if (entry.name != null) 1 else 0).coerceAtLeast(1)), LinearLayout.LayoutParams(MATCH, WRAP, 1f))
            }
            for (piece in pieces) {
                addView(look.piece(piece, palette.background).apply {
                    contentDescription = context.getString(R.string.paste_copied, piece)
                    // While picking, the whole card is picked.
                    if (picking == null) followFinger(this, entry, this@column) { pasteText(piece) }
                }, fullWidth().apply { topMargin = dp(4) })
            }
            if (!entry.isImage && !isList) addView(content.time(entry), fullWidth().apply { topMargin = dp(2) })
        }
        if (entry.pinned) drag?.add(entry.id, card)
        picking?.let { return letPick(card, entry, it) }
        followFinger(card, entry, card) { paste(entry, card) }
        return card
    }

    private fun outline() = GradientDrawable().apply {
        cornerRadius = host.keyCornerRadiusPx
        setStroke(dp(2), palette.keyEnterBg)
    }

    private val shownPieces get() = if (isList) 1 else 2

    private fun createMenu(entry: ClipboardHistory.Entry): View {
        // Those its card has no room for.
        val pieces = piecesOf(entry).drop(shownPieces).map { piece ->
            look.piece(piece, palette.keyActionBg).apply {
                gravity = Gravity.CENTER_VERTICAL
                maxWidth = dp(240)
                contentDescription = context.getString(R.string.paste_copied, piece)
                onTap(host) { pasteText(piece) }
            }
        }
        // As wide as the menu, a card of the list says it all by itself.
        return menu.create(question, entry, folderOf(entry), folders, pieces, withText = !isList || entry.isImage)
    }

    /** A card low in the panel opens its [menu] out of sight. */
    private fun showOnce(menu: View) {
        if (!justAsked) return
        justAsked = false
        menu.post { menu.requestRectangleOnScreen(Rect(0, 0, menu.width, menu.height + dp(8))) }
    }

    private fun letPick(card: View, entry: ClipboardHistory.Entry, picking: ClipPicking): View {
        val place = picking.ids.indexOf(entry.id)
        card.isSelected = place != -1
        if (card.isSelected) card.foreground = outline()
        card.onTap(host) {
            picking.toggle(entry)
            refresh()
        }
        return FrameLayout(context).apply {
            addView(card, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(content.place(if (place == -1) null else place + 1), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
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
        touched.setOnTouchListener(CardGestures(card, object : CardGestures.Listener {
            override fun onTouched() {
                cardTouched = true
                // Held, it may be moved to any place of the list.
                addRows(toCome.size)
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
        }, drag.takeIf { entry.pinned }, throws = true))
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

    override fun pastePicked() {
        val texts = picking?.clips.orEmpty().map { it.text }
        pasteText(texts.joinToString(ClipboardSettings.CLIPBOARD_JOINTS[ClipboardSettings.CLIPBOARD_JOINT.get(context)]))
    }

    override fun joinPicked() {
        val pictures = picking?.clips.orEmpty().mapNotNull { it.imageFileName }
        pick(several = false)
        context.startActivity(
            Intent(context, JoinActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(JoinActivity.EXTRA_PICTURES, pictures.toTypedArray())
        )
    }

    private fun pasteText(text: String) {
        host.perform(PasteCopied(text))
        host.tapTo(Panel.NONE)
    }

    private companion object {
        const val TICK_MS = 15_000L
        /** More than the panel has room for. */
        const val ROWS_AT_ONCE = 8
        const val ROWS_PER_FRAME = 3
        /** No narrower than this, side by side. */
        const val COLUMN_DP = 190
    }
}
