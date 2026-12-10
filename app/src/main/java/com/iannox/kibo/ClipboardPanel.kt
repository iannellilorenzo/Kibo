package com.iannox.kibo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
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
import com.iannox.kibo.KeyboardView.Companion.STYLE_ACTION
import com.iannox.kibo.KeyboardView.Companion.STYLE_ENTER
import com.iannox.kibo.KeyboardView.Companion.STYLE_NORMAL
import java.io.File
import kotlin.math.abs

/**
 * The clipboard history in place of the keys: tap a clip to paste it, swipe it away to delete it,
 * hold it for pin and delete buttons. The list follows clips as they arrive and expire.
 */
internal class ClipboardPanel(
    private val keyboard: KeyboardView,
    private val entries: () -> List<ClipboardHistory.Entry>,
    private val onPin: (Long) -> Unit,
    private val onDelete: (Long) -> Unit,
    private val onClear: () -> Unit
) {
    private val context = keyboard.context
    private val palette get() = keyboard.palette
    private val handler = Handler(Looper.getMainLooper())
    private val thumbnailCache = LruCache<String, Bitmap>(KiboPrefs.MAX_CLIPBOARD_ITEMS)

    var isOpen = false
        set(value) {
            field = value
            expandedId = null
        }
    private var expandedId: Long? = null
    private var list: LinearLayout? = null

    // Rebuilding the list under a finger cancels its swipe or long-press, so refreshes wait for the lift.
    private var cardTouched = false
    private var refreshDeferred = false

    // Remaining times count down on screen even when no clip arrives or expires.
    private val expiryTicker = object : Runnable {
        override fun run() {
            if (!isOpen) return
            refresh()
            handler.postDelayed(this, 15_000L)
        }
    }

    /** Stops the countdown; the list stays, so a refresh from the service still lands. */
    fun stopTicker() = handler.removeCallbacks(expiryTicker)

    /** The keyboard is about to drop its views: forget the list they held. */
    fun detach() {
        stopTicker()
        list = null
    }

    private fun dp(value: Int) = keyboard.dp(value)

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
        background = keyboard.keyBackgroundForStyle(style)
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
            text = "CLIPBOARD • TAP PASTE • SWIPE DEL • HOLD PIN"
            maxLines = 1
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

        topBar.addView(button("Clear", STYLE_ACTION, 12f, 10, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply {
            marginEnd = dp(6)
        }) {
            expandedId = null
            onClear()
            keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            refresh()
        })

        topBar.addView(button("ABC", STYLE_ENTER, 12f, 12, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32))) {
            isOpen = false
            keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
            handler.post { keyboard.renderLayout() }
        })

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
        val box = list ?: return
        if (isOpen) {
            populate(box)
        }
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
                text = "Tap to allow photo access for automatic screenshots"
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.keyEnterText)
                background = keyboard.keyBackgroundForStyle(STYLE_ENTER)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
                setOnClickListener {
                    val intent = Intent(context, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("request_media_permission", true)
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
                text = "Clipboard is empty — copy text or screenshots to see them here"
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

    private fun loadThumbnail(fileName: String): Bitmap? {
        thumbnailCache.get(fileName)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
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
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            thumbnailCache.put(fileName, bmp)
            bmp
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
            background = keyboard.keyBackgroundForStyle(if (entry.pinned) STYLE_ACTION else STYLE_NORMAL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        if (entry.isImage && entry.imageFileName != null) {
            val previewFrame = FrameLayout(context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isExpanded) 130 else 86))
            }

            val imageView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(loadThumbnail(entry.imageFileName))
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
                text = if (entry.pinned) "📌 Pinned" else ""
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

            actionsBar.addView(button(if (entry.pinned) "Unpin" else "Pin", STYLE_ENTER, 11.5f, 8, LayoutParams(0, dp(30), 1f).apply {
                marginEnd = dp(4)
            }) {
                expandedId = null
                onPin(entry.id)
                keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                refresh()
            })

            actionsBar.addView(button("Del", STYLE_ACTION, 11.5f, 8, LayoutParams(0, dp(30), 1f).apply {
                marginEnd = dp(4)
            }) {
                expandedId = null
                onDelete(entry.id)
                keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                refresh()
            })

            actionsBar.addView(button("✕", STYLE_ACTION, 11.5f, 8, LayoutParams(dp(30), dp(30))) {
                expandedId = null
                refresh()
            })

            card.addView(actionsBar)
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val lpTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var swiping = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!swiping) {
                longPressed = true
                keyboard.triggerHaptic(HapticFeedbackConstants.LONG_PRESS)
                expandedId = if (expandedId == entry.id) null else entry.id
                cardTouched = false
                refreshDeferred = false
                refresh()
            }
        }

        card.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    swiping = false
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
                            keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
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
                    } else if (!longPressed) {
                        val ok = if (entry.isImage && entry.imageFileName != null) {
                            keyboard.onToolbarCommand(KiboImeService.CMD_PASTE_IMAGE, entry.imageFileName)
                        } else {
                            keyboard.onToolbarCommand(KiboImeService.CMD_PASTE_TEXT, entry.text)
                        }
                        if (!ok && entry.isImage) {
                            // The panel stays open on the tile, so the user can pick text instead.
                            keyboard.triggerHaptic(HapticFeedbackConstants.REJECT)
                            keyboard.flashTooltip(v, Rect(0, 0, v.width, v.height), "This field can't take images", 2500L)
                            return@setOnTouchListener true
                        }
                        if (ok) keyboard.triggerHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
                        isOpen = false
                        handler.post { keyboard.renderLayout() }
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
}
