package com.iannox.kibo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import java.io.File

/**
 * Makes a [QrCode] of a text or of a Wi-Fi network, to send as a picture. The keys write in its
 * fields ([Panel.QR_CODE]), and the code changes with them.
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
    private var isWorking = false

    private var fields = emptyMap<Field, TextView>()
    private var fieldRows: LinearLayout? = null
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
        typed.getValue(Field.TEXT).append(text.ifEmpty { textAtHand() })
    }

    private fun textAtHand(): String {
        val read = written()?.read()
        val selected = read?.run { text.substring(selection.start - start, selection.end - start) }
        return listOf(selected, read?.text).firstOrNull { !it.isNullOrBlank() }
            ?: clips().filter { !it.isImage && !it.pinned }.maxByOrNull { it.createdAtMs }?.text.orEmpty()
    }

    override fun edit(action: Int, payload: Int): Boolean {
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
        addView(ImageView(context).apply {
            background = context.roundedBox(palette.keyBg, 12)
            clipToOutline = true
            preview = this
        }, square(dp(heightDp - 8)).apply { marginEnd = dp(6) })
        addView(context.column {
            addView(bar(), LayoutParams(MATCH, 0, 1f))
            addView(context.column().also { fieldRows = it }, LayoutParams(MATCH, 0, 2f))
        }, stretched(MATCH))
        showFields()
    }

    private fun bar() = context.row {
        fun icon(icon: Int, name: Int, action: View.() -> Unit) =
            context.panelIcon(icon, name, palette.barText).apply { onTap(host) { action() } }
        addView(icon(R.drawable.ic_set_close, R.string.done) { host.switchTo(Panel.NONE) }, LayoutParams(dp(34), MATCH))
        val kinds = listOf(R.string.qr_text to Field.TEXT, R.string.qr_wifi to Field.NETWORK).map { (name, field) ->
            context.textView(context.getString(name), 13f, host.labelFont) {
                setFittingTextSize(13f)
                gravity = Gravity.CENTER
                maxLines = 1
            } to field
        }
        val tabs = SectionTabs(host, kinds.map { it.first }, ink = palette.barText) { writeIn(kinds[it].second) }
        if (isWifi) tabs.highlight(1)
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
        showFields()
    }

    /** One for a text, two for a network. */
    private fun showFields() {
        val rows = fieldRows ?: return
        rows.removeAllViews()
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
        update()
    }

    private fun update() {
        for ((field, view) in fields) view.show(field)
        val content = query
        code = if (content.isBlank()) null else QrCode.of(content)
        preview?.apply {
            // Blurred between its modules, it would not look like what is sent.
            setImageDrawable(code?.toBitmap(PREVIEW_PX)?.let { BitmapDrawable(resources, it).apply { isFilterBitmap = false } })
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
        host.makeSticker(button, code.toBitmap(sidePx), make) {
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
