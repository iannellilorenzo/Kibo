package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Makes stickers of the pictures it is opened with, by [StickerPickerActivity] or by another app: which folder, and which words. */
class StickerMakerActivity : Activity() {
    private var pictures: List<Uri> = emptyList()
    private var folder = StickerFolders.NONE
    private lateinit var page: LinearLayout
    private lateinit var scrolled: LinearLayout
    private lateinit var header: View
    private lateinit var preview: StickerPreview
    private lateinit var folders: LinearLayout
    /** Empty until the picture is known to be a still one. */
    private lateinit var captionRows: LinearLayout
    private var topText = ""
    private var bottomText = ""
    private val styleListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showCaption() }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        pictures = picturesIn(intent)
        if (pictures.isEmpty()) {
            Toast.makeText(this, getString(R.string.sticker_no_picture), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        folder = intent.getIntExtra(StickerPickerActivity.EXTRA_FOLDER, StickerFolders.NONE)
        page = createContent()
        placeTop()
        setContentView(page)
        KiboPrefs.registerChangeListener(this, styleListener)
        readFirst()
    }

    // The manifest keeps the screen from being made anew as the phone turns.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        placeTop()
    }

    override fun onDestroy() {
        KiboPrefs.unregisterChangeListener(this, styleListener)
        super.onDestroy()
    }

    /** Android puts there what an app shares, however it was sent. */
    private fun picturesIn(intent: Intent): List<Uri> {
        val clip = intent.clipData ?: return emptyList()
        // A path to a file would be opened as Kibo's own.
        return List(clip.itemCount) { clip.getItemAt(it).uri }.filter { it?.scheme == ContentResolver.SCHEME_CONTENT }
            .take(StickerPickerActivity.MAX_AT_ONCE)
    }

    private fun createContent() = column {
        setBackgroundColor(uiColor(R.color.kb_background))
        padForSystemBarsAndKeyboard()
        header = row {
            setPadding(dp(8), dp(8), dp(16), dp(8))
            addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { finish() })
            addView(textView(resources.getQuantityString(R.plurals.stickers_new, pictures.size, pictures.size), 22f) {
                setPadding(dp(6), 0, dp(6), 0)
                layoutParams = stretched()
            })
            addView(accentPill(getString(R.string.add)) {}.apply { setOnClickListener { addAll(this) } })
        }
        preview = StickerPreview(context).apply { layoutParams = fullWidth(dp(PREVIEW_DP)) }
        addView(ScrollView(context).apply {
            scrolled = column {
                setPadding(dp(16), dp(4), dp(16), dp(16))
                captionRows = column()
                addView(captionRows)
                addView(titledSection(R.string.sticker_folder, R.string.sticker_folder_desc, topDp = 12))
                folders = row()
                addView(HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(folders)
                })
                showFolders()
            }
            addView(scrolled)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** In sight while the words are written; on a phone on its side it would leave no room for them above the keyboard. */
    private fun placeTop() {
        val holder = if (resources.configuration.screenHeightDp >= 600) page else scrolled
        for ((i, view) in listOf(header, preview).withIndex()) {
            (view.parent as? ViewGroup)?.removeView(view)
            holder.addView(view, i)
        }
    }

    private fun readFirst() = Thread {
        val picture = try {
            Stickers.read(this, pictures[0])
        } catch (_: Throwable) {
            // Adding it will say so.
            null
        }
        runOnUiThread {
            if (isDestroyed || picture == null) return@runOnUiThread
            preview.picture = picture.bitmap
            when {
                pictures.size > 1 -> Unit
                picture.movesAs != null -> captionRows.addView(rowSubtitle(getString(R.string.sticker_text_still_only)))
                else -> addCaptionRows()
            }
        }
    }.start()

    private fun addCaptionRows() = with(captionRows) {
        addView(captionField(R.string.sticker_text_top, EditorInfo.IME_ACTION_NEXT) { topText = it })
        addView(captionField(R.string.sticker_text_bottom, EditorInfo.IME_ACTION_DONE) { bottomText = it })
        addView(segmentedSelector(KiboPrefs.CAPTION_SIZE_PCT, listOf(
            70 to getString(R.string.sticker_text_small),
            KiboPrefs.CAPTION_SIZE_PCT.default to getString(R.string.sticker_text_medium),
            140 to getString(R.string.sticker_text_large)
        )).apply { layoutParams = fullWidth().apply { topMargin = dp(12) } })
        addView(colorSwatches(R.string.sticker_text_color, KiboPrefs.CAPTION_COLOR, CAPTION_COLORS).apply { setPadding(0, dp(12), 0, dp(6)) })
        addView(withButton(rowTitle(getString(R.string.theme_font)).apply { layoutParams = stretched() }, fontButton()))
        val capitals = materialSwitch(KiboPrefs.CAPTION_CAPS.get(context)) { KiboPrefs.CAPTION_CAPS.set(context, it) }
        addView(withButton(rowTitle(getString(R.string.sticker_text_caps)).apply { layoutParams = stretched() }, capitals).apply {
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { capitals.toggle() }
        })
    }

    private fun captionField(hint: Int, action: Int, onText: (String) -> Unit) = EditText(this).apply {
        this.hint = getString(hint)
        textSize = 15f
        setTextColor(uiColor(R.color.key_text))
        setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = action or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        filters = arrayOf(InputFilter.LengthFilter(MAX_CAPTION))
        background = roundedBox(uiColor(R.color.key_bg), 22)
        setPadding(dp(16), dp(11), dp(16), dp(11))
        layoutParams = fullWidth().apply { topMargin = dp(8) }
        onTextChanged {
            onText(it)
            showCaption()
        }
    }

    private fun fontButton(): Button {
        val fonts = listOf(StickerCaption.MEME_FONT to getString(R.string.sticker_text_font_meme)) + KeyFonts.all(this)
        fun picked() = fonts.indexOfFirst { it.first == KiboPrefs.CAPTION_FONT.get(this) }.coerceAtLeast(0)
        lateinit var button: Button
        button = smallButton(fonts[picked()].second) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.theme_font))
                .setSingleChoiceItems(fonts.map { it.second }.toTypedArray(), picked()) { dialog, i ->
                    KiboPrefs.CAPTION_FONT.set(this, fonts[i].first)
                    button.text = fonts[i].second
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
        return button
    }

    private fun showCaption() {
        preview.caption = StickerCaption.of(this, topText, bottomText)
    }

    private fun showFolders() {
        folders.removeAllViews()
        fun add(choice: TextView) = folders.addView(choice.apply {
            minWidth = dp(52)
            setPadding(dp(14), 0, dp(14), 0)
        }, wrapped(dp(44)).apply { marginEnd = dp(6) })
        fun choice(label: String, id: Int) = choiceButton(label, id == folder) {
            folder = id
            showFolders()
        }
        add(choice(getString(R.string.sticker_folder_none), StickerFolders.NONE))
        for (one in StickerFolders.all(this)) add(choice(one.emoji, one.id).apply {
            contentDescription = getString(R.string.sticker_folder_name, one.emoji)
        })
        add(choiceButton(getString(R.string.sticker_folder_new), picked = false, onClick = ::askNewFolder))
    }

    private fun askNewFolder() {
        val grid = EmojiGridView(this)
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.sticker_folder_emoji))
            .setView(ScrollView(this).apply { addView(grid) })
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
        fun pick(emoji: String) {
            folder = StickerFolders.add(this, emoji).id
            showFolders()
            dialog.dismiss()
        }
        grid.apply {
            setContent(EmojiData.categories(context), uiColor(R.color.key_text), uiColor(R.color.key_action_bg), "")
            tones = KiboPrefs.getEmojiTones(context)
            defaultTone = KiboPrefs.EMOJI_DEFAULT_TONE.get(context)
            onPick = ::pick
            onPickForm = { _, form -> pick(form) }
        }
    }

    private fun addAll(button: View) {
        button.isEnabled = false
        addStickersAndFinish(pictures, folder, StickerCaption.of(this, topText, bottomText), tellIfDone = intent.action != null)
    }

    /** The sticker as it will be. */
    private class StickerPreview(context: Context) : View(context) {
        var picture: Bitmap? = null
            set(value) {
                field = value
                invalidate()
            }
        var caption: StickerCaption? = null
            set(value) {
                field = value
                invalidate()
            }
        private val card = context.roundedBox(context.uiColor(R.color.key_bg), 20)
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        private val place = RectF()

        override fun onDraw(canvas: Canvas) {
            val side = minOf(width, height)
            canvas.translate((width - side) / 2f, (height - side) / 2f)
            card.setBounds(0, 0, side, side)
            card.draw(canvas)
            val picture = picture ?: return
            val scale = side / maxOf(picture.width, picture.height).toFloat()
            val left = (side - picture.width * scale) / 2
            val top = (side - picture.height * scale) / 2
            place.set(left, top, side - left, side - top)
            canvas.drawBitmap(picture, null, place, smooth)
            caption?.draw(canvas, side.toFloat())
        }
    }

    companion object {
        private const val PREVIEW_DP = 200
        private const val MAX_CAPTION = 80
        private val CAPTION_COLORS = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFEB3B.toInt(), 0xFFFF5252.toInt(), 0xFF69F0AE.toInt(), 0xFF40C4FF.toInt()
        )

        /** Puts Kibo among the apps a picture can be shared to, or takes it away. */
        fun syncSharing(context: Context): Unit = context.packageManager.setComponentEnabledSetting(
            // Its name in the manifest, which does not follow the application id.
            ComponentName(context, "com.iannox.kibo.ShareStickers"),
            if (KiboPrefs.STICKER_SHARE.get(context)) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }
}

/**
 * Closes the screen only once done: the right to read the pictures goes with it. The manifest keeps it from
 * being made anew meanwhile, as the new one would never be told to close.
 */
internal fun Activity.addStickersAndFinish(
    pictures: List<Uri>,
    folder: Int,
    caption: StickerCaption? = null,
    tellIfDone: Boolean = false
) = Thread {
    val refused = pictures.asReversed().count { picture ->
        try {
            Stickers.add(this, picture, folder, caption)
            false
        } catch (_: Throwable) {
            // Broken, too large even for the memory, or no longer there.
            true
        }
    }
    runOnUiThread {
        val texts = AppLanguage.localize(this).resources
        val message = when {
            refused > 0 -> texts.getQuantityString(R.plurals.stickers_refused, refused, refused)
            tellIfDone -> texts.getString(R.string.stickers_added)
            else -> null
        }
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }
}.start()
