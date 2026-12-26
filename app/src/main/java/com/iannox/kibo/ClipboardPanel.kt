package com.iannox.kibo

import android.content.Intent
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.KeySpec.Companion.STYLE_NORMAL

/**
 * The clipboard history in place of the keys: tap a clip to paste it, swipe it away to delete it,
 * hold it for pin and delete buttons. The list follows clips as they arrive and expire. Its search
 * ([Panel.CLIPBOARD_SEARCH]) goes over the texts only.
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
    private val thumbnails = Thumbnails(KiboClipboardProvider.getImagesDir(context), KiboPrefs.CLIPBOARD_MAX_ITEMS.max)
    private fun dp(value: Int) = context.dp(value)

    val search = PanelSearch(host, Panel.CLIPBOARD, R.string.search_clipboard, R.string.back_to_clipboard, ::addResults)

    /** Kept while the panel is open: the list is built again every few seconds. */
    private val pieces = HashMap<Long, List<String>>()

    private var expandedId: Long? = null
    private var list: LinearLayout? = null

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
        expandedId = null
        pieces.clear()
    }

    /** The keyboard is about to drop its views: forget the list they held. */
    fun detach() {
        stopTicker()
        list = null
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
        list = clips
        populate(clips)
        stopTicker()
        handler.postDelayed(expiryTicker, TICK_MS)
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(createTopBar(), fullWidth(dp(36)).apply { bottomMargin = dp(6) })
            addView(ScrollView(context).apply { addView(clips) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
    }

    private fun createTopBar() = context.row {
        addView(boldText(context.getString(R.string.clipboard_header), 11f).apply {
            gravity = Gravity.CENTER_VERTICAL
            shrinkToFit(maxSp = 11, lines = 2)
            setTextColor(palette.barText)
            letterSpacing = 0.05f
            alpha = 0.7f
        }, stretched(MATCH).apply { marginEnd = dp(6) })
        addView(context.panelIcon(R.drawable.ic_key_enter_search, R.string.search_clipboard, palette.barText).apply {
            setOnClickListener {
                search.start()
                host.tapTo(Panel.CLIPBOARD_SEARCH)
            }
        }, square(dp(32)).apply { marginEnd = dp(6) })
        addView(button(context.getString(R.string.clear), STYLE_ACTION, 12f, 10) {
            changeClips(onClear)
        }, wrapped(dp(32)).apply { marginEnd = dp(6) })
        addView(button("ABC", STYLE_ENTER, 12f, 12) {
            host.tapTo(Panel.NONE)
        }.apply { contentDescription = context.getString(R.string.letters) }, wrapped(dp(32)))
    }

    fun refresh() {
        search.refresh()
        if (cardTouched) {
            refreshDeferred = true
            return
        }
        list?.let { populate(it) }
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
        expandedId = null
        change()
        host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        refresh()
    }

    private fun toggleActions(entry: ClipboardHistory.Entry) {
        expandedId = if (expandedId == entry.id) null else entry.id
        refresh()
    }

    private fun populate(clips: LinearLayout) {
        clips.removeAllViews()
        if (!ClipboardHistory.hasScreenshotReadPermission(context)) clips.addView(createPhotoAccessButton())

        val entries = saved()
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
        val reason = if (KiboPrefs.isIncognito(context)) R.string.clipboard_incognito else R.string.clipboard_empty
        return context.textView(context.getString(reason), 14f, color = palette.barText) {
            gravity = Gravity.CENTER
            alpha = 0.6f
            setPadding(dp(12), dp(28), dp(12), dp(28))
        }
    }

    private fun piecesOf(entry: ClipboardHistory.Entry): List<String> = when {
        entry.isImage || !KiboPrefs.CLIPBOARD_PIECES.get(context) -> emptyList()
        else -> pieces.getOrPut(entry.id) { ClipPieces.of(entry.text) }
    }

    private fun createCard(entry: ClipboardHistory.Entry): View {
        val expanded = expandedId == entry.id
        val card = context.column {
            background = host.keyBackground(if (entry.pinned) STYLE_ACTION else STYLE_NORMAL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            if (entry.isImage && entry.imageFileName != null) {
                addView(createPicture(entry, entry.imageFileName), fullWidth(dp(if (expanded) 130 else 86)))
            } else {
                val pieces = piecesOf(entry).let { if (expanded) it else it.take(PIECES_WHEN_CLOSED) }
                addView(createText(entry, maxLines = if (expanded) 8 else 4 - pieces.size))
                for (piece in pieces) {
                    addView(createPiece(piece, palette.background).apply {
                        contentDescription = context.getString(R.string.paste_copied, piece)
                        followFinger(this, entry, this@column) { pasteText(piece) }
                    }, fullWidth().apply { topMargin = dp(4) })
                }
                addView(createTextFooter(entry), fullWidth().apply { topMargin = dp(4) })
            }
            if (expanded) addView(createActions(entry), fullWidth().apply { topMargin = dp(8) })
        }
        followFinger(card, entry, card) { paste(entry, card) }
        return card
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
            override fun onThrown() = host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            override fun onGone() {
                if (expandedId == entry.id) expandedId = null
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
        addView(boldText(if (entry.pinned) context.getString(R.string.pinned) else "", 10.5f).apply { alpha = 0.75f }, stretched())
        addView(boldText(timeLeft(entry), 10.5f).apply { alpha = 0.55f })
    }

    private fun createActions(entry: ClipboardHistory.Entry) = context.row {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        addView(button(context.getString(if (entry.pinned) R.string.unpin else R.string.pin), STYLE_ENTER, 11.5f, 8) {
            changeClips { onPin(entry.id) }
        }.apply { shrinkToFit(maxSp = 12) }, stretched(dp(30)).apply { marginEnd = dp(4) })
        addView(button(context.getString(R.string.del), STYLE_ACTION, 11.5f, 8) {
            changeClips { onDelete(entry.id) }
        }.apply { shrinkToFit(maxSp = 12) }, stretched(dp(30)).apply { marginEnd = dp(4) })
        addView(button("✕", STYLE_ACTION, 11.5f, 8) { toggleActions(entry) }.apply {
            contentDescription = context.getString(R.string.dismiss)
        }, square(dp(30)))
    }

    /** Rounded up to the minute, so a clip still there never says zero. */
    private fun timeLeft(entry: ClipboardHistory.Entry): String {
        val ms = ClipboardHistory.expiresAt(context, entry) - System.currentTimeMillis()
        val minutes = (ms.coerceAtLeast(0L) + 59_999L) / 60_000L
        return when {
            minutes < 60 -> "${minutes}m"
            minutes % 60 == 0L -> "${minutes / 60}h"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
    }

    private fun paste(entry: ClipboardHistory.Entry, card: View) {
        val pasted = host.perform(
            if (entry.isImage && entry.imageFileName != null) PasteImage(entry.imageFileName) else CommitText(entry.text)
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

    private fun pasteText(text: String) {
        host.perform(CommitText(text))
        host.tapTo(Panel.NONE)
    }

    private companion object {
        const val TICK_MS = 15_000L
        const val PIECES_WHEN_CLOSED = 2
    }
}
