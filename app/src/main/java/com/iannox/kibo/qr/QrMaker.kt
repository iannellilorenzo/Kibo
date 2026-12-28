package com.iannox.kibo.qr

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.keyboard.SendCode
import com.iannox.kibo.panels.KeysTarget
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.SectionTabs
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.panels.tabColor
import com.iannox.kibo.prefs.IntSetting
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.makeSticker
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.SearchQuery
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.hexOf
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.readableOn
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.writing.WrittenText
import java.io.File

/**
 * Makes a [QrCode] of a text or of a Wi-Fi network, to send as a picture. The keys write in its
 * fields ([Panel.QR_CODE]), and the code changes with them. It looks as the user's [QrStyle] says.
 */
internal class QrMaker(
    private val host: PanelHost,
    private val written: () -> WrittenText?,
    private val clips: () -> List<ClipboardHistory.Entry>
) : KeysTarget {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    private enum class Field(val hint: Int) { TEXT(R.string.qr_text_hint), NETWORK(R.string.qr_network_hint), PASSWORD(R.string.qr_password_hint) }

    private val typed = Field.entries.associateWith { StringBuilder() }
    private var active = Field.TEXT
    private val isWifi get() = active != Field.TEXT
    private var code: QrCode? = null
    private var style = QrStyle()
    /** The style takes the place of the fields. */
    private var isStyling = false
    private var colorsAt = 0
    private var isWorking = false

    private var fields = emptyMap<Field, TextView>()
    private var rows: LinearLayout? = null
    private var tabs: SectionTabs? = null
    private var preview: ImageView? = null
    private var sendButton: View? = null

    /** What the code says: what a rotation of the screen goes on from. */
    override val query: String
        get() = when {
            !isWifi -> typed.getValue(Field.TEXT).toString()
            typed.getValue(Field.NETWORK).isEmpty() -> ""
            else -> QrCode.wifi(typed.getValue(Field.NETWORK).toString(), typed.getValue(Field.PASSWORD).toString())
        }

    override val stripDp get() = SIDE_DP

    /** Without a [text], from what is selected, what is written or what was copied last. */
    override fun start(text: String) {
        typed.values.forEach { it.setLength(0) }
        active = Field.TEXT
        isStyling = false
        typed.getValue(Field.TEXT).append(text.ifEmpty { textAtHand() })
    }

    private fun textAtHand(): String {
        val read = written()?.read()
        val selected = read?.run { text.substring(selection.start - start, selection.end - start) }
        return listOf(selected, read?.text).firstOrNull { !it.isNullOrBlank() }
            ?: clips().filter { !it.isImage && !it.pinned }.maxByOrNull { it.createdAtMs }?.text.orEmpty()
    }

    override fun edit(action: Int, payload: Int): Boolean {
        // What is written is to be seen.
        if (isStyling) writeIn(active)
        when (SearchQuery.edit(typed.getValue(active), action, payload)) {
            SearchQuery.Edit.CHANGED -> update()
            SearchQuery.Edit.DONE -> if (active == Field.NETWORK) writeIn(Field.PASSWORD) else sendButton?.let(::send)
            SearchQuery.Edit.IGNORED -> return false
        }
        return true
    }

    override fun buildStrip(heightDp: Int): View = context.row {
        setBackgroundColor(palette.strip)
        setPadding(dp(6), dp(4), dp(6), dp(4))
        layoutParams = fullWidth(dp(heightDp))
        addView(FrameLayout(context).apply {
            addView(ImageView(context).apply {
                background = context.roundedBox(palette.keyBg, 12)
                clipToOutline = true
                preview = this
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            // Over the empty edge of the code, or just about.
            addView(context.panelIcon(R.drawable.ic_set_palette, R.string.qr_style, palette.keyEnterText).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = oval(palette.keyEnterBg)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.BOTTOM or Gravity.END))
            contentDescription = context.getString(R.string.qr_style)
            onTap(host) {
                isStyling = !isStyling
                showRows()
            }
        }, square(dp(heightDp - 8)).apply { marginEnd = dp(6) })
        addView(context.column {
            addView(bar(), LayoutParams(MATCH, 0, 1f))
            addView(context.column().also { rows = it }, LayoutParams(MATCH, 0, 2f))
        }, stretched(MATCH))
        reloadStyle()
    }

    private fun bar() = context.row {
        fun icon(icon: Int, name: Int, action: View.() -> Unit) =
            context.panelIcon(icon, name, palette.barText).apply { onTap(host) { action() } }
        addView(icon(R.drawable.ic_set_close, R.string.done) { host.switchTo(Panel.NONE) }, LayoutParams(dp(34), MATCH))
        val names = listOf(R.string.qr_text, R.string.qr_wifi).map { name ->
            context.textView(context.getString(name), 13f, host.labelFont) {
                setFittingTextSize(13f)
                gravity = Gravity.CENTER
                maxLines = 1
            }
        }
        val tabs = SectionTabs(host, names, ink = palette.barText) { writeIn(if (it == 0) Field.TEXT else Field.NETWORK) }
        this@QrMaker.tabs = tabs
        addView(tabs.view, stretched(MATCH).apply { marginEnd = dp(2) })
        addView(icon(R.drawable.ic_drawing_save, R.string.drawing_save) {
            make(this, Stickers.SIDE_PX, { Stickers.addDrawing(context, it, StickerFolders.NONE) }) {
                host.tooltip.flash(this, context.getString(R.string.emoji_mix_saved), 2000L)
            }
        }, LayoutParams(dp(36), MATCH).apply { marginEnd = dp(2) })
        addView(context.panelIcon(R.drawable.ic_key_enter_send, R.string.qr_send, palette.keyEnterText).apply {
            background = host.keyBackground(KeySpec.STYLE_ENTER)
            onTap(host) { send(this) }
            sendButton = this
        }, LayoutParams(dp(48), MATCH))
    }

    private fun writeIn(field: Field) {
        active = field
        isStyling = false
        showRows()
    }

    private fun showRows() {
        tabs?.highlight(if (isWifi) 1 else 0)
        val rows = rows ?: return
        rows.removeAllViews()
        fields = emptyMap()
        if (isStyling) {
            rows.addView(colors(), LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(4) })
            rows.addView(shapes(), LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(4) })
        } else {
            showFields(rows)
        }
        update()
    }

    /** One for a text, two for a network. */
    private fun showFields(rows: LinearLayout) {
        fields = (if (isWifi) listOf(Field.NETWORK, Field.PASSWORD) else listOf(Field.TEXT)).associateWith { field ->
            context.textView("", 15f, host.keyFont, palette.keyText) {
                setFittingTextSize(15f)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = if (isWifi) 1 else 3
                setPadding(dp(12), 0, dp(12), 0)
                if (isWifi) onTap(host) { writeIn(field) }
            }
        }
        for (field in fields.values) rows.addView(field, LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(4) })
    }

    /** [QrCenterActivity] changes it over the keyboard. */
    fun reloadStyle() {
        style = QrStyle.current(context)
        showRows()
    }

    /** Of the code, and after them those of its paper. */
    private fun colors() = HorizontalScrollView(context).apply {
        // Built again at each choice, it stays where it was.
        setOnScrollChangeListener { _, x, _, _, _ -> colorsAt = x }
        val before = colorsAt
        post { scrollX = before }
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        val recent = ScreenSettings.getRecentColors(context).toList()
        addView(context.row {
            for (ink in QrStyle.inks(recent)) addView(swatch(ink, R.string.qr_ink, QrSettings.QR_INK, radiusDp = 13))
            addView(View(context).apply { setBackgroundColor(withAlpha(palette.barText, 0x55)) }, LayoutParams(dp(1), dp(24)).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            })
            for (paper in QrStyle.papers(recent)) addView(swatch(paper, R.string.qr_paper, QrSettings.QR_PAPER, radiusDp = 6))
        }, ViewGroup.LayoutParams(WRAP, MATCH))
    }

    private fun swatch(color: Int, name: Int, setting: IntSetting, radiusDp: Int) = FrameLayout(context).apply {
        layoutParams = LayoutParams(dp(34), MATCH)
        contentDescription = context.getString(name, hexOf(color))
        isSelected = setting.get(context) == color
        if (isSelected) background = context.roundedBox(withAlpha(palette.barText, 0x33), 10)
        addView(View(context).apply {
            background = context.roundedBox(color, radiusDp).apply { setStroke(dp(1), withAlpha(palette.barText, 0x66)) }
        }, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        onTap(host) {
            setting.set(context, color)
            reloadStyle()
        }
    }

    private fun shapes() = context.row {
        fun add(name: Int, label: String, isPicked: Boolean, params: LayoutParams, action: () -> Unit) = addView(
            context.textView(label, 16f, host.labelFont) {
                setFittingTextSize(16f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                contentDescription = context.getString(name)
                isSelected = isPicked
                val fill = if (isPicked) host.tabColor else palette.keyBg
                background = context.roundedBox(fill, 12)
                setTextColor(if (isPicked) readableOn(fill) else palette.keyText)
                onTap(host, action)
            }, params.apply { marginEnd = dp(4) }
        )
        fun shape(name: Int, label: String, isRound: Boolean) = add(name, label, style.isRound == isRound, LayoutParams(dp(38), MATCH)) {
            QrSettings.QR_ROUND.set(context, isRound)
            reloadStyle()
        }
        shape(R.string.qr_square, "■", isRound = false)
        shape(R.string.qr_round, "●", isRound = true)
        val label = when (val center = style.center) {
            is QrStyle.Center.Emoji -> center.emoji
            is QrStyle.Center.Photo -> context.getString(R.string.qr_photo)
            null -> context.getString(R.string.qr_center_add)
        }
        add(R.string.qr_center, label, isPicked = false, stretched(MATCH)) {
            context.startActivity(Intent(context, QrCenterActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        if (style.center != null) add(R.string.qr_center_remove, "✕", isPicked = false, LayoutParams(dp(38), MATCH)) {
            QrStyle.setCenter(context, "")
            reloadStyle()
        }
    }

    private fun update() {
        for ((field, view) in fields) view.show(field)
        val content = query
        // One too long for that has room for a smaller middle.
        code = if (content.isBlank()) null else style.center?.let { QrCode.of(content, QrMending.MOST) } ?: QrCode.of(content)
        preview?.apply {
            // Blurred between its modules, it would not look like what is sent.
            setImageDrawable(code?.let { style.toBitmap(it, PREVIEW_PX) }?.let { BitmapDrawable(resources, it).apply { isFilterBitmap = false } })
            contentDescription = context.getString(if (code == null) R.string.qr_empty else R.string.tool_qr)
        }
    }

    private fun TextView.show(field: Field) {
        val text = typed.getValue(field)
        // What was typed last stays in sight. A text of more lines can only be cut at its end.
        this.text = if (text.isEmpty()) context.getString(field.hint) else if (isWifi) text else text.takeLast(SHOWN_CHARS)
        ellipsize = if (text.isEmpty() || !isWifi) TextUtils.TruncateAt.END else TextUtils.TruncateAt.START
        setTextColor(if (text.isEmpty()) withAlpha(palette.keyText, 0x80) else palette.keyText)
        background = context.roundedBox(palette.keyBg, 16).apply { if (field == active) setStroke(dp(2), palette.keyEnterBg) }
    }

    private fun send(button: View) = make(button, PICTURE_PX, { QrPictures.keep(context, it) }) { name ->
        // Closed meanwhile, the field may be another one.
        if (!button.isAttachedToWindow) return@make
        if (host.perform(SendCode(name))) host.switchTo(Panel.NONE)
        else host.tooltip.flash(button, context.getString(R.string.images_not_accepted), 2500L)
    }

    private fun make(button: View, sidePx: Int, make: (Bitmap) -> String, use: (String) -> Unit) {
        if (isWorking) return
        val code = code ?: return host.tooltip.flash(button, context.getString(if (query.isBlank()) R.string.qr_empty else R.string.qr_too_long), 2500L)
        isWorking = true
        host.makeSticker(button, style.toBitmap(code, sidePx), make) {
            isWorking = false
            it?.let(use)
        }
    }

    private companion object {
        const val SIDE_DP = 132
        const val PREVIEW_PX = 512
        const val PICTURE_PX = 1024
        const val SHOWN_CHARS = 90
    }
}

/** The codes sent. An app may take a while to read one, so each stays until a later one is made: it may hold the password of a network. */
internal object QrPictures {
    private const val KEPT_MS = 60 * 60 * 1000L

    fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().cacheDir, "qr_codes")

    /** Tells the name it has there. Not for the main thread. */
    fun keep(context: Context, picture: Bitmap): String {
        val folder = folder(context).apply { mkdirs() }
        val now = System.currentTimeMillis()
        folder.listFiles { file -> file.lastModified() < now - KEPT_MS }?.forEach { it.delete() }
        val file = File(folder, "qr_$now.png")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.name
    }
}
