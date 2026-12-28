package com.iannox.kibo.clipboard

import android.content.Intent
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.EditClip
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_NORMAL
import com.iannox.kibo.keyboard.PasteCopied
import com.iannox.kibo.keyboard.PasteImage
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.PanelSearch
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.panels.tapTo
import com.iannox.kibo.pictures.JoinActivity
import com.iannox.kibo.pictures.RetouchActivity
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textButton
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
    private val entries: () -> List<ClipboardHistory.Entry>,
    private val onPin: (Long) -> Unit,
    private val onDelete: (Long) -> Unit,
    private val onClear: () -> Unit
) {
    private val context = host.view.context
    private val palette get() = host.palette
    private val handler = Handler(Looper.getMainLooper())
    private val thumbnails = Thumbnails(KiboClipboardProvider.getImagesDir(context), ClipboardSettings.CLIPBOARD_MAX_ITEMS.max, forWideViews = true)
    private fun dp(value: Int) = context.dp(value)

    val search = PanelSearch(host, Panel.CLIPBOARD, R.string.search_clipboard, R.string.back_to_clipboard, ::addResults)

    /** Kept while the panel is open: the list is built again every few seconds. */
    private val pieces = HashMap<Long, List<String>>()

    /** What the open card asks. */
    private enum class Asking { WHAT, WHICH_FOLDER, TO_DELETE }

    private var expandedId: Long? = null
    private var asking = Asking.WHAT
    private var list: LinearLayout? = null

    /** The bar and the folders, over the [list]. */
    private var top: LinearLayout? = null
    private var folder = ClipFolders.NONE
    private var folders = emptyList<ClipFolder>()

    /** The texts to paste together or the pictures to join, in the order they were tapped; null while a tap pastes one. */
    private var picked: MutableList<Long>? = null
    private var picksPictures = false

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

    /** Stops the countdown; the list stays, so a refresh from the service still lands. */
    fun stopTicker() = handler.removeCallbacks(expiryTicker)

    /** Off screen: the next opening starts with every card collapsed. */
    fun onClosed() {
        close()
        folder = ClipFolders.NONE
        picked = null
        pieces.clear()
    }

    private fun close() {
        expandedId = null
        asking = Asking.WHAT
    }

    /** The keyboard is about to drop its views: forget the list they held. */
    fun detach() {
        stopTicker()
        list = null
        top = null
    }

    /** The panel's flat bold buttons; Enter-styled ones take the Enter key's text color. */
    private fun button(label: String, style: Int, textSp: Float, padDp: Int, onClick: () -> Unit) =
        context.textButton(label, textSp, onClick = onClick).apply {
            setFittingTextSize(textSp)
            setTextColor(if (style == STYLE_ENTER) palette.keyEnterText else palette.keyText)
            background = host.keyBackground(style)
            setPadding(dp(padDp), 0, dp(padDp), 0)
        }

    private fun boldText(text: String, sizeSp: Float) = context.textView(text, sizeSp, Typeface.DEFAULT_BOLD, palette.keyText)

    fun build(totalHeightPx: Int): View {
        val clips = context.column()
        val top = context.column()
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
            addView(top)
            addView(ScrollView(context).apply { addView(clips) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
    }

    private fun showTop() {
        val top = top ?: return
        top.removeAllViews()
        top.addView(picked?.let(::createPickingBar) ?: createTopBar(), fullWidth(dp(36)).apply { bottomMargin = dp(6) })
        if (folders.isNotEmpty()) top.addView(createFolderTabs(), fullWidth(dp(32)).apply { bottomMargin = dp(6) })
    }

    private fun title(text: String) = boldText(text, 11f).apply {
        gravity = Gravity.CENTER_VERTICAL
        shrinkToFit(maxSp = 11, lines = 2)
        setTextColor(palette.barText)
        letterSpacing = 0.05f
        alpha = 0.7f
    }

    private fun barIcon(icon: Int, name: Int, onClick: () -> Unit) =
        context.panelIcon(icon, name, palette.barText).apply { onTap(host, onClick) }

    private fun createTopBar() = context.row {
        addView(title(context.getString(R.string.clipboard_header)), stretched(MATCH).apply { marginEnd = dp(6) })
        addView(barIcon(R.drawable.ic_key_enter_search, R.string.search_clipboard) {
            search.start()
            host.switchTo(Panel.CLIPBOARD_SEARCH)
        }, square(dp(32)).apply { marginEnd = dp(2) })
        addView(barIcon(R.drawable.ic_clip_several, R.string.clip_paste_several) {
            close()
            pickAmong(ArrayList())
        }, square(dp(32)).apply { marginEnd = dp(6) })
        // What it clears is not on show in a folder.
        if (folder == ClipFolders.NONE) addView(button(context.getString(R.string.clear), STYLE_ACTION, 12f, 10) {
            changeClips(onClear)
        }, wrapped(dp(32)).apply { marginEnd = dp(6) })
        else addView(button(context.getString(R.string.clip_folder_change), STYLE_ACTION, 12f, 10) {
            askFolder(folder)
        }, wrapped(dp(32)).apply { marginEnd = dp(6) })
        addView(button("ABC", STYLE_ENTER, 12f, 12) {
            host.tapTo(Panel.NONE)
        }.apply { contentDescription = context.getString(R.string.letters) }, wrapped(dp(32)))
    }

    private fun createPickingBar(picked: List<Long>) = context.row {
        addView(barIcon(R.drawable.ic_set_close, R.string.cancel) { pickAmong(null) }, square(dp(32)).apply { marginEnd = dp(6) })
        val count = picked.size
        addView(title(
            if (count == 0) context.getString(R.string.clip_paste_several_desc)
            else context.resources.getQuantityString(R.plurals.clips_picked, count, count)
        ), stretched(MATCH).apply { marginEnd = dp(6) })
        if (count > 1 && picksPictures) addView(button(context.getString(R.string.join), STYLE_ENTER, 12f, 14) { join(picked) }, wrapped(dp(32)))
        else if (count > 0 && !picksPictures) addView(button(context.getString(R.string.tool_paste), STYLE_ENTER, 12f, 14) { pasteTogether(picked) }, wrapped(dp(32)))
    }

    private fun pickAmong(clips: MutableList<Long>?) {
        picked = clips
        showTop()
        refresh()
    }

    private fun createFolderTabs() = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(context.row {
            fun add(tab: View) = addView(tab, wrapped(MATCH).apply { marginEnd = dp(6) })
            add(folderTab(ClipFolders.NONE, context.getString(R.string.recent), dot = null))
            for (one in folders) add(folderTab(one.id, one.name, one.color).apply {
                setOnLongClickListener {
                    host.haptic(HapticFeedbackConstants.LONG_PRESS)
                    askFolder(one.id)
                    true
                }
            })
            addView(barIcon(R.drawable.ic_folder_add, R.string.clip_folder_new) { askFolder(ClipFolders.NONE) }, LinearLayout.LayoutParams(dp(40), MATCH))
        })
    }

    private fun folderTab(id: Int, name: String, dot: Int?) = createFolderName(name, dot).apply {
        isSelected = id == folder
        background = context.roundedBox(if (isSelected) palette.keyActionBg else palette.keyBg, 16).apply {
            if (isSelected) setStroke(dp(2), dot ?: palette.keyEnterBg)
        }
        onTap(host) {
            close()
            folder = id
            showTop()
            refresh()
        }
    }

    private fun createFolderName(name: String, dot: Int?) = context.textView(name, 13f, color = palette.keyText) {
        setFittingTextSize(13f)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(12), 0, dp(12), 0)
        if (dot == null) return@textView
        setCompoundDrawablesRelative(oval(dot).apply { setBounds(0, 0, dp(10), dp(10)) }, null, null, null)
        compoundDrawablePadding = dp(6)
    }

    /** Asks what [folder] is like, or a new one that [clip] goes in. */
    private fun askFolder(folder: Int, clip: Long? = null) {
        context.startActivity(
            Intent(context, ClipFolderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(ClipFolderActivity.EXTRA_FOLDER, folder)
                .apply { if (clip != null) putExtra(ClipFolderActivity.EXTRA_CLIP, clip) }
        )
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
    private fun changeClips(change: () -> Unit) {
        close()
        change()
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        refresh()
    }

    private fun toggleActions(entry: ClipboardHistory.Entry) {
        val opens = expandedId != entry.id
        close()
        if (opens) expandedId = entry.id
        refresh()
    }

    private fun ask(entry: ClipboardHistory.Entry, what: Asking) {
        expandedId = entry.id
        asking = what
        refresh()
    }

    private fun isKeptForever(entry: ClipboardHistory.Entry) = folderOf(entry)?.keepsForever == true

    private fun folderOf(entry: ClipboardHistory.Entry) = folders.find { it.id == entry.folder }

    private fun populate(clips: LinearLayout) {
        clips.removeAllViews()
        if (folder == ClipFolders.NONE && !Screenshots.canRead(context)) clips.addView(createPhotoAccessButton())

        val entries = saved().filter { (folderOf(it)?.id ?: ClipFolders.NONE) == folder }
        if (entries.isEmpty()) clips.addView(createEmptyLabel())
        for (pair in entries.chunked(2)) {
            clips.addView(LinearLayout(context).apply {
                layoutParams = fullWidth().apply { bottomMargin = dp(6) }
                addView(createCard(pair[0]), stretched().apply { marginEnd = dp(3) })
                // An odd clip out keeps to its half of the row.
                addView(pair.getOrNull(1)?.let(::createCard) ?: View(context), stretched().apply { marginStart = dp(3) })
            })
        }
    }

    private fun saved() = try {
        entries()
    } catch (_: Exception) {
        emptyList()
    }

    private fun addResults(results: LinearLayout, query: String) {
        val found = ClipSearch.find(saved(), query)
        for (entry in found) {
            results.addView(createPiece(ClipSearch.excerpt(entry.text, query), palette.keyBg).apply {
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

    private fun createPiece(text: String, fill: Int) = context.textView(text, 14f, color = palette.keyText) {
        setFittingTextSize(14f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = context.roundedBox(fill, 12)
    }

    private fun createPhotoAccessButton() = button(context.getString(R.string.allow_photo_access), STYLE_ENTER, 12f, 12) {
        context.startActivity(
            Intent(context, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(SettingsActivity.EXTRA_ASK_PHOTO_ACCESS, true)
        )
    }.apply {
        setPadding(dp(12), dp(8), dp(12), dp(8))
        layoutParams = fullWidth().apply { bottomMargin = dp(6) }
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
        val place = picked?.indexOf(entry.id) ?: -1
        val card = context.column {
            background = host.keyBackground(if (entry.pinned) STYLE_ACTION else STYLE_NORMAL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            val pieces = piecesOf(entry).let { if (expanded) it else it.take(PIECES_WHEN_CLOSED) }
            if (entry.isImage && entry.imageFileName != null) {
                addView(createPicture(entry, entry.imageFileName), fullWidth(dp(if (expanded) 130 else 86)))
            } else {
                addView(createText(entry, maxLines = if (expanded) 8 else 4 - pieces.size))
            }
            for (piece in pieces) {
                addView(createPiece(piece, palette.background).apply {
                    contentDescription = context.getString(R.string.paste_copied, piece)
                    // While picking, the whole card is picked.
                    if (picked == null) followFinger(this, entry, this@column) { pasteText(piece) }
                }, fullWidth().apply { topMargin = dp(4) })
            }
            if (!entry.isImage) addView(createTextFooter(entry), fullWidth().apply { topMargin = dp(4) })
            if (expanded) addView(when (asking) {
                Asking.WHAT -> createActions(entry)
                Asking.WHICH_FOLDER -> createFolderChoice(entry)
                Asking.TO_DELETE -> createDeleteQuestion(entry)
            }, fullWidth().apply { topMargin = dp(8) })
        }
        if (picked == null) followFinger(card, entry, card) { paste(entry, card) }
        else letPick(card, entry, place)
        return card
    }

    /** A tap puts it after those already picked, or takes it out. */
    private fun letPick(card: LinearLayout, entry: ClipboardHistory.Entry, place: Int) {
        // Texts are pasted together and pictures joined, never one with the other.
        if (!picked.isNullOrEmpty() && entry.isImage != picksPictures) {
            card.alpha = 0.35f
            return
        }
        if (place != -1) {
            card.addView(boldText("${place + 1}", 13f).apply {
                gravity = Gravity.CENTER
                setTextColor(palette.keyEnterText)
                background = context.roundedBox(palette.keyEnterBg, 12)
            }, 0, LinearLayout.LayoutParams(dp(24), dp(24)).apply { bottomMargin = dp(4) })
        }
        card.isSelected = place != -1
        card.onTap(host) {
            picked?.let {
                if (it.isEmpty()) picksPictures = entry.isImage
                if (!it.remove(entry.id)) {
                    if (picksPictures && it.size == JoinActivity.MOST) return@onTap host.haptic(HapticFeedbackConstants.REJECT)
                    it.add(entry.id)
                }
                pickAmong(it)
            }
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
            override fun onHold() {
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                unfreeze()
                toggleActions(entry)
            }
            // The list stays frozen until the card is out of sight.
            override fun onThrown(): Boolean {
                val goes = !isKeptForever(entry)
                host.haptic(if (goes) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.REJECT)
                if (!goes) handler.post { ask(entry, Asking.TO_DELETE) }
                return goes
            }
            override fun onGone() {
                if (expandedId == entry.id) close()
                unfreeze()
                onDelete(entry.id)
                refresh()
            }
        }))
    }

    private fun createPicture(entry: ClipboardHistory.Entry, fileName: String) = FrameLayout(context).apply {
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            thumbnails.show(fileName, this)
            contentDescription = context.getString(R.string.image)
            background = context.roundedBox(palette.background, 6)
            clipToOutline = true
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        val expiry = timeLeft(entry)
        addView(boldText(if (entry.pinned) "📌 $expiry" else expiry, 10f).apply {
            background = context.roundedBox(palette.popupBg, 6)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
    }

    private fun createText(entry: ClipboardHistory.Entry, maxLines: Int) =
        context.textView(entry.text, 13.5f, color = palette.keyText) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }

    private fun createTextFooter(entry: ClipboardHistory.Entry) = context.row {
        // In its folder the name would only be repeated.
        val pinned = entry.pinned && folderOf(entry) == null
        addView(boldText(if (pinned) context.getString(R.string.pinned) else "", 10.5f).apply { alpha = 0.75f }, stretched())
        addView(boldText(timeLeft(entry), 10.5f).apply { alpha = 0.55f })
    }

    private fun cardButton(label: String, style: Int = STYLE_ACTION, onClick: () -> Unit) =
        button(label, style, 11.5f, 8, onClick).apply { shrinkToFit(maxSp = 12) }

    private fun createActions(entry: ClipboardHistory.Entry) = context.column {
        for (action in ClipAction.offered(context, entry.code ?: entry.text, entry.createdAtMs)) {
            lateinit var button: View
            button = cardButton(context.getString(action.kind.label, action.moment(context)), STYLE_NORMAL) { start(action, button) }.apply {
                background = context.roundedBox(palette.background, 12)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(button, fullWidth(dp(32)).apply { bottomMargin = dp(4) })
        }
        addView(context.row {
            // Out of its folder, a clip is among the others again: too much for a button that says nothing of it.
            if (folderOf(entry) == null) addView(cardButton(context.getString(if (entry.pinned) R.string.unpin else R.string.pin), STYLE_ENTER) {
                changeClips { onPin(entry.id) }
            }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(cardButton(context.getString(R.string.del)) {
                if (isKeptForever(entry)) ask(entry, Asking.TO_DELETE) else changeClips { onDelete(entry.id) }
            }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(button("✕", STYLE_ACTION, 11.5f, 8) { toggleActions(entry) }.apply {
                contentDescription = context.getString(R.string.dismiss)
            }, square(dp(30)))
        })
        addView(context.row {
            if (entry.imageFileName != null) addView(cardButton(context.getString(R.string.retouch)) { retouch(entry.imageFileName) }, stretched(dp(30)).apply { marginEnd = dp(4) })
            else if (ClipboardSettings.CLIP_EDIT.get(context)) addView(cardButton(context.getString(R.string.clip_edit)) {
                if (host.perform(EditClip(entry.id, entry.text))) close()
            }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(cardButton(context.getString(R.string.clip_folder)) { ask(entry, Asking.WHICH_FOLDER) }, stretched(dp(30)))
        }, fullWidth().apply { topMargin = dp(4) })
    }

    private fun start(action: ClipAction, button: View) {
        if (host.perform(Start(action))) return close()
        host.haptic(HapticFeedbackConstants.REJECT)
        host.tooltip.flash(button, context.getString(R.string.clip_no_app), 2500L)
    }

    private fun retouch(picture: String) {
        // The picture that comes out of it is not this card's.
        close()
        context.startActivity(
            // Without the second one, a picture left there earlier would come back in place of this.
            Intent(context, RetouchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(RetouchActivity.EXTRA_PICTURE, picture)
        )
    }

    private fun createFolderChoice(entry: ClipboardHistory.Entry) = context.column {
        fun add(choice: View) = addView(choice, fullWidth(dp(32)).apply { topMargin = dp(4) })
        for (one in folders) if (one.id != entry.folder) add(createFolderName(one.name, one.color).apply {
            background = host.keyBackground(STYLE_NORMAL)
            setOnClickListener { changeClips { ClipboardHistory.move(context, entry.id, one.id) } }
        })
        if (folderOf(entry) != null) add(cardButton(context.getString(R.string.clip_folder_leave)) {
            changeClips { ClipboardHistory.move(context, entry.id, ClipFolders.NONE) }
        })
        add(cardButton(context.getString(R.string.clip_folder_new), STYLE_ENTER) { askFolder(ClipFolders.NONE, entry.id) })
        add(cardButton(context.getString(R.string.cancel)) { ask(entry, Asking.WHAT) })
    }

    private fun createDeleteQuestion(entry: ClipboardHistory.Entry) = context.column {
        addView(boldText(context.getString(R.string.clip_forever_delete), 12f))
        addView(context.row {
            addView(cardButton(context.getString(R.string.del), STYLE_ENTER) { changeClips { onDelete(entry.id) } }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(cardButton(context.getString(R.string.cancel)) { toggleActions(entry) }, stretched(dp(30)))
        }, fullWidth().apply { topMargin = dp(6) })
    }

    /** Rounded up to the minute, so a clip still there never says zero. */
    private fun timeLeft(entry: ClipboardHistory.Entry): String {
        val ms = (ClipboardHistory.expiresAt(context, entry) ?: return context.getString(R.string.clip_forever)) - System.currentTimeMillis()
        val minutes = (ms.coerceAtLeast(0L) + 59_999L) / 60_000L
        return when {
            minutes < 60 -> "${minutes}m"
            minutes % 60 == 0L -> "${minutes / 60}h"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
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
    private fun pasteTogether(picked: List<Long>) {
        val texts = saved().associate { it.id to it.text }
        pasteText(picked.mapNotNull(texts::get).joinToString(ClipboardSettings.CLIPBOARD_JOINTS[ClipboardSettings.CLIPBOARD_JOINT.get(context)]))
    }

    private fun join(picked: List<Long>) {
        val names = saved().associate { it.id to it.imageFileName }
        pickAmong(null)
        context.startActivity(
            Intent(context, JoinActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(JoinActivity.EXTRA_PICTURES, picked.mapNotNull(names::get).toTypedArray())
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
