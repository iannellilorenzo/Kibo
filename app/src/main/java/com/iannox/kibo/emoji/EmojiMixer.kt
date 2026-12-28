package com.iannox.kibo.emoji

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.panels.tabColor
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.makeSticker
import com.iannox.kibo.stickers.sendSticker
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.readableOn
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/** Where [EmojiPanel] lets two emoji be put together into a sticker. They stay until it is closed, to send more than one. */
internal class EmojiMixer(private val host: PanelHost, private val onClose: () -> Unit) {
    private val context = host.view.context
    private val palette get() = host.palette
    private var mix = EmojiMix()
        set(value) {
            field = value
            paper?.invalidate()
        }
    /** Whether the next one picked is what goes over the other. */
    private var picksOver = false
    private var paper: Paper? = null
    private var slots: List<TextView> = emptyList()
    private var isWorking = false

    private fun dp(value: Int) = context.dp(value)

    fun clear() {
        mix = EmojiMix()
        picksOver = false
    }

    /** The emoji of [grid], which scrolls in [scroller] with its [tabs], are picked rather than written. */
    fun build(grid: EmojiGridView, scroller: View, tabs: View): View = context.column {
        grid.onPick = ::pick
        grid.onPickForm = { _, form -> pick(form) }
        addView(context.row {
            setPadding(dp(4), dp(4), dp(4), dp(2))
            addView(context.column {
                addView(Paper(context).also { paper = it }, LayoutParams(MATCH, 0, 1f))
                addView(slotRow(), fullWidth(dp(40)).apply { topMargin = dp(4) })
            }, LayoutParams(0, MATCH, 2f).apply { marginEnd = dp(4) })
            addView(context.column {
                addView(scroller, LayoutParams(MATCH, 0, 1f))
                addView(tabs, fullWidth(dp(34)))
            }, LayoutParams(0, MATCH, 3f))
        }, LayoutParams(MATCH, 0, 1f))
        addView(bar(), fullWidth(dp(44)))
    }

    private fun pick(emoji: String) {
        mix = if (picksOver) mix.copy(over = emoji) else mix.copy(base = emoji)
        // The first is followed by the other, which can then be changed over and over.
        if (mix.over == null) picksOver = true
        showSlots()
    }

    private fun slotRow() = context.row {
        slots = listOf(false, true).map { over ->
            context.textView("", 20f, color = palette.barText) {
                gravity = Gravity.CENTER
                contentDescription = context.getString(if (over) R.string.emoji_mix_over else R.string.emoji_mix_base)
                onTap(host) {
                    picksOver = over
                    showSlots()
                }
            }
        }
        for ((i, slot) in slots.withIndex()) addView(slot, stretched(MATCH).apply { if (i > 0) marginStart = dp(4) })
        showSlots()
    }

    private fun showSlots() {
        for ((i, slot) in slots.withIndex()) {
            slot.text = (if (i == 0) mix.base else mix.over) ?: "+"
            slot.isSelected = (i == 1) == picksOver
            val color = if (slot.isSelected) host.tabColor else palette.keyBg
            slot.background = context.roundedBox(color, 12)
            slot.setTextColor(readableOn(color))
        }
    }

    private fun bar() = context.row {
        setPadding(dp(4), dp(3), dp(4), dp(3))
        fun add(button: View, weight: Float = 1f) = addView(button, LayoutParams(0, MATCH, weight).apply { marginStart = dp(2) })
        fun icon(icon: Int, name: Int, action: View.() -> Unit) = context.panelIcon(icon, name, palette.barText).apply { onTap(host) { action() } }
        fun sign(text: String, name: Int, action: () -> Unit) = context.textView(text, 20f, host.labelFont, palette.barText) {
            gravity = Gravity.CENTER
            contentDescription = context.getString(name)
            onTap(host, action)
        }
        add(icon(R.drawable.ic_set_close, R.string.back_to_emoji) { onClose() })
        add(sign("−", R.string.emoji_mix_smaller) { mix = mix.resized(mix.sizePct - 10f) })
        add(sign("+", R.string.emoji_mix_larger) { mix = mix.resized(mix.sizePct + 10f) })
        add(icon(R.drawable.ic_tb_redo, R.string.emoji_mix_turn) { mix = mix.turned(15f) })
        add(icon(R.drawable.ic_emoji_behind, R.string.emoji_mix_behind) { mix = mix.copy(behind = !mix.behind) })
        add(icon(R.drawable.ic_drawing_save, R.string.drawing_save) {
            make(this, { Stickers.addDrawing(context, it, StickerFolders.NONE) }) {
                host.tooltip.flash(this, context.getString(R.string.emoji_mix_saved), 2000L)
            }
        }.apply { background = host.keyBackground(KeySpec.STYLE_ACTION) }, weight = 1.3f)
        add(context.panelIcon(R.drawable.ic_key_enter_send, R.string.emoji_mix_send, palette.keyEnterText).apply {
            background = host.keyBackground(KeySpec.STYLE_ENTER)
            onTap(host) {
                // Closed meanwhile, the field may be another one.
                make(this, { Stickers.prepareDrawing(context, it) }) { name -> if (isAttachedToWindow) host.sendSticker(this, name) }
            }
        }, weight = 1.3f)
    }

    private fun <T : Any> make(button: View, make: (Bitmap) -> T, use: (T) -> Unit) {
        if (isWorking) return
        if (!mix.isWhole) return host.tooltip.flash(button, context.getString(R.string.emoji_mix_pick), 2000L)
        isWorking = true
        host.makeSticker(button, mix.toBitmap(Stickers.SIDE_PX), make) {
            isWorking = false
            it?.let(use)
        }
    }

    /** A finger moves what is over the other; two of them make it larger and turn it. */
    @SuppressLint("ViewConstructor")
    private inner class Paper(context: Context) : View(context) {
        private var lastX = 0f
        private var lastY = 0f
        private var lastAngle = 0f
        private var firstSpan = 1f
        private var firstSizePct = 0
        private val unit get() = minOf(width, height) / EmojiMix.SEEN

        init {
            background = context.roundedBox(if (Color.luminance(palette.background) > 0.5f) 0xFFDADCE2.toInt() else 0xFF3A3C42.toInt(), 14)
            clipToOutline = true
            contentDescription = context.getString(R.string.emoji_mix_paper)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.translate(width / 2f, height / 2f)
            mix.draw(canvas, unit)
        }

        // Nothing to click: what a finger does here can be done from the bar too.
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                    lastAngle = angle(event)
                    firstSpan = span(event)
                    firstSizePct = mix.sizePct
                }
                MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) {
                    mix = mix.moved((event.x - lastX) / unit, (event.y - lastY) / unit)
                } else if (event.pointerCount == 2) {
                    val angle = angle(event)
                    // From where it started: a whole size at a time, slow fingers would never change it.
                    mix = mix.turned(angle - lastAngle).resized(firstSizePct * span(event) / firstSpan)
                    lastAngle = angle
                }
            }
            // The finger that stays is not where the other one was.
            val finger = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == 0) 1 else 0
            lastX = event.getX(finger)
            lastY = event.getY(finger)
            return true
        }

        private fun angle(event: MotionEvent) = atan2(event.getY(1) - event.getY(0), event.getX(1) - event.getX(0)) * 180 / PI.toFloat()

        private fun span(event: MotionEvent) = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(1f)
    }
}
