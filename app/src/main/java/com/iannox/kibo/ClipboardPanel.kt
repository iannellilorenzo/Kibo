package com.iannox.kibo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.HORIZONTAL
import android.widget.LinearLayout.LayoutParams
import android.widget.LinearLayout.VERTICAL
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.KeySpec.Companion.STYLE_NORMAL
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * The clipboard history in place of the keys: tap a clip to paste it, swipe it away to delete it,
 * hold it for pin and delete buttons. The list follows clips as they arrive and expire.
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
    private val thumbnailCache = LruCache<String, Bitmap>(KiboPrefs.CLIPBOARD_MAX_ITEMS.max)
    private fun dp(value: Int) = context.dp(value)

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
            handler.postDelayed(this, 15_000L)
        }
    }

    /** Stops the countdown; the list stays, so a refresh from the service still lands. */
    fun stopTicker() = handler.removeCallbacks(expiryTicker)

    /** Off screen: the next opening starts with every card collapsed. */
    fun onClosed() {
        expandedId = null
    }

    /** The keyboard is about to drop its views: forget the list they held. */
    fun detach() {
        stopTicker()
        list = null
    }

    /** The panel's flat bold buttons; Enter-styled ones take the Enter key's text color. */
    private fun button(
        label: String,
        style: Int,
        textSp: Float,
        padHDp: Int,
        params: LayoutParams,
        onClick: () -> Unit
    ) = Button(context).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (style == STYLE_ENTER) palette.keyEnterText else palette.keyText)
        background = host.keyBackground(style)
        setPadding(dp(padHDp), 0, dp(padHDp), 0)
        minimumHeight = 0
        minimumWidth = 0
        layoutParams = params
        setOnClickListener { onClick() }
    }

    fun build(totalHeightPx: Int): View {
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, totalHeightPx)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply {
                bottomMargin = dp(6)
            }
        }

        topBar.addView(TextView(context).apply {
            text = context.getString(R.string.clipboard_header)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.05f
            setTextColor(palette.keyText)
            alpha = 0.7f
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        })

        topBar.addView(button(context.getString(R.string.clear), STYLE_ACTION, 12f, 10, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply {
            marginEnd = dp(6)
        }) {
            expandedId = null
            onClear()
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            refresh()
        })

        topBar.addView(button("ABC", STYLE_ENTER, 12f, 12, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32))) {
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            host.switchTo(Panel.NONE)
        }.apply { contentDescription = context.getString(R.string.letters) })

        panel.addView(topBar)

        val scroller = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val listBox = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        list = listBox
        populate(listBox)

        scroller.addView(listBox)
        panel.addView(scroller)
        stopTicker()
        handler.postDelayed(expiryTicker, 15_000L)
        return panel
    }

    fun refresh() {
        if (cardTouched) {
            refreshDeferred = true
            return
        }
        list?.let { populate(it) }
    }

    private fun releaseCard() {
        cardTouched = false
        if (refreshDeferred) {
            refreshDeferred = false
            // Posted: a CANCEL can arrive from inside removeAllViews, mid-rebuild.
            handler.post { refresh() }
        }
    }

    private fun populate(listBox: LinearLayout) {
        listBox.removeAllViews()

        if (!ClipboardHistory.hasScreenshotReadPermission(context)) {
            listBox.addView(Button(context).apply {
                text = context.getString(R.string.allow_photo_access)
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyEnterText)
                background = host.keyBackground(STYLE_ENTER)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
                setOnClickListener {
                    val intent = Intent(context, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(SettingsActivity.EXTRA_ASK_PHOTO_ACCESS, true)
                    }
                    context.startActivity(intent)
                }
            })
        }

        val entries = try {
            entries()
        } catch (_: Exception) {
            emptyList()
        }

        if (entries.isEmpty()) {
            listBox.addView(TextView(context).apply {
                text = context.getString(
                    if (KiboPrefs.INCOGNITO.get(context)) R.string.clipboard_incognito else R.string.clipboard_empty
                )
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.keyText)
                alpha = 0.6f
                setPadding(dp(12), dp(28), dp(12), dp(28))
            })
            return
        }

        for (pair in entries.chunked(2)) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }

            val leftCard = buildCard(pair[0]).apply {
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(3)
                }
            }
            row.addView(leftCard)

            if (pair.size > 1) {
                val rightCard = buildCard(pair[1]).apply {
                    layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(3)
                    }
                }
                row.addView(rightCard)
            } else {
                row.addView(View(context).apply {
                    layoutParams = LayoutParams(0, 0, 1f).apply {
                        marginStart = dp(3)
                    }
                })
            }

            listBox.addView(row)
        }
    }

    /** A screenshot takes tens of milliseconds to decode: the first time, its card fills in a moment later. */
    private fun showThumbnail(view: ImageView, fileName: String) {
        val cached = thumbnailCache.get(fileName)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        thumbnailDecoder.execute {
            // A rebuilt list asks again for what it was still waiting for.
            val bitmap = thumbnailCache.get(fileName)
                ?: decodeThumbnail(fileName)?.also { thumbnailCache.put(fileName, it) }
                ?: return@execute
            handler.post { view.setImageBitmap(bitmap) }
        }
    }

    private fun decodeThumbnail(fileName: String): Bitmap? {
        val file = File(KiboClipboardProvider.getImagesDir(context), fileName)
        if (!file.exists()) return null

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 480 || bounds.outHeight / sample > 480) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildCard(entry: ClipboardHistory.Entry): View {
        val isExpanded = expandedId == entry.id

        val remainingMs = ClipboardHistory.expiresAt(context, entry) - System.currentTimeMillis()
        val remainingMin = (remainingMs.coerceAtLeast(0L) + 59_999L) / 60_000L
        val ttlBadgeText = if (remainingMin >= 60) {
            val h = remainingMin / 60
            val m = remainingMin % 60
            if (m == 0L) "${h}h" else "${h}h ${m}m"
        } else {
            "${remainingMin}m"
        }

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = host.keyBackground(if (entry.pinned) STYLE_ACTION else STYLE_NORMAL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        if (entry.isImage && entry.imageFileName != null) {
            val previewFrame = FrameLayout(context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isExpanded) 130 else 86))
            }

            val imageView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                showThumbnail(this, entry.imageFileName)
                contentDescription = context.getString(R.string.image)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(palette.background)
                }
                clipToOutline = true
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            previewFrame.addView(imageView)

            val metaPill = TextView(context).apply {
                text = if (entry.pinned) "📌 $ttlBadgeText" else ttlBadgeText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(palette.popupBg)
                }
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                ).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
            }
            previewFrame.addView(metaPill)
            card.addView(previewFrame)
        } else {
            card.addView(TextView(context).apply {
                text = entry.text
                maxLines = if (isExpanded) 8 else 4
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(palette.keyText)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            })

            val footerRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                }
            }

            footerRow.addView(TextView(context).apply {
                text = if (entry.pinned) context.getString(R.string.pinned) else ""
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                alpha = 0.75f
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            })

            footerRow.addView(TextView(context).apply {
                text = ttlBadgeText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyText)
                alpha = 0.55f
            })

            card.addView(footerRow)
        }

        if (isExpanded) {
            val actionsBar = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                }
            }

            actionsBar.addView(button(context.getString(if (entry.pinned) R.string.unpin else R.string.pin), STYLE_ENTER, 11.5f, 8, LayoutParams(0, dp(30), 1f).apply {
                marginEnd = dp(4)
            }) {
                expandedId = null
                onPin(entry.id)
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                refresh()
            })

            actionsBar.addView(button(context.getString(R.string.del), STYLE_ACTION, 11.5f, 8, LayoutParams(0, dp(30), 1f).apply {
                marginEnd = dp(4)
            }) {
                expandedId = null
                onDelete(entry.id)
                host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                refresh()
            })

            actionsBar.addView(button("✕", STYLE_ACTION, 11.5f, 8, LayoutParams(dp(30), dp(30))) {
                expandedId = null
                refresh()
            }.apply { contentDescription = context.getString(R.string.dismiss) })

            card.addView(actionsBar)
        }

        fun paste() {
            val ok = if (entry.isImage && entry.imageFileName != null) {
                host.perform(PasteImage(entry.imageFileName))
            } else {
                host.perform(CommitText(entry.text))
            }
            if (!ok && entry.isImage) {
                // The panel stays open on the tile, so the user can pick text instead.
                host.haptic(HapticFeedbackConstants.REJECT)
                host.tooltip.flash(card, context.getString(R.string.images_not_accepted), 2500L)
                return
            }
            if (ok) host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            host.switchTo(Panel.NONE)
        }

        fun toggleActions() {
            expandedId = if (expandedId == entry.id) null else entry.id
            refresh()
        }

        // For screen readers, whose taps are no touches; the touch listener below handles fingers.
        card.setOnClickListener { paste() }
        card.setOnLongClickListener {
            toggleActions()
            true
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val lpTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var swiping = false
        var scrolling = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!swiping) {
                longPressed = true
                host.haptic(HapticFeedbackConstants.LONG_PRESS)
                cardTouched = false
                refreshDeferred = false
                toggleActions()
            }
        }

        card.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    swiping = false
                    scrolling = false
                    longPressed = false
                    cardTouched = true
                    v.isPressed = true
                    handler.postDelayed(longPressRunnable, lpTimeout)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!swiping && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f) {
                        swiping = true
                        v.isPressed = false
                        handler.removeCallbacks(longPressRunnable)
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    } else if (!swiping && abs(dy) > touchSlop) {
                        // A list too short to scroll never takes the gesture over, and lifting would paste.
                        scrolling = true
                        v.isPressed = false
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (swiping) {
                        v.translationX = dx
                        val progress = (abs(dx) / (v.width.coerceAtLeast(1) * 0.45f)).coerceIn(0f, 1f)
                        v.alpha = 1f - progress * 0.7f
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    v.isPressed = false
                    val dx = ev.rawX - downRawX
                    val swipedOut = swiping && abs(dx) >= v.width.coerceAtLeast(1) * 0.35f
                    // A swiped-out card keeps the list frozen until its exit animation ends.
                    if (!swipedOut) releaseCard()
                    if (swiping) {
                        if (swipedOut) {
                            val targetX = if (dx > 0) v.width.toFloat() else -v.width.toFloat()
                            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                            v.animate()
                                .translationX(targetX)
                                .alpha(0f)
                                .setDuration(140L)
                                .setListener(object : AnimatorListenerAdapter() {
                                    override fun onAnimationEnd(animation: Animator) {
                                        if (expandedId == entry.id) {
                                            expandedId = null
                                        }
                                        cardTouched = false
                                        refreshDeferred = false
                                        onDelete(entry.id)
                                        refresh()
                                    }
                                })
                                .start()
                        } else {
                            v.animate().translationX(0f).alpha(1f).setDuration(140L).start()
                        }
                    } else if (!longPressed && !scrolling) {
                        paste()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    v.isPressed = false
                    releaseCard()
                    if (swiping) {
                        v.animate().translationX(0f).alpha(1f).setDuration(120L).start()
                    }
                    true
                }
                else -> false
            }
        }

        return card
    }

    private companion object {
        val thumbnailDecoder = Executors.newSingleThreadExecutor { r ->
            Thread(r, "kibo-thumbnails").apply { isDaemon = true }
        }
    }
}
