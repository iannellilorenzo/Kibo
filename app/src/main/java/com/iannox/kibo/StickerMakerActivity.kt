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

/** Makes stickers of the pictures or videos it is opened with, by [StickerPickerActivity] or by another app: which folder, which part of them and which words. */
class StickerMakerActivity : Activity() {
    private var pictures: List<Uri> = emptyList()
    private var folder = StickerFolders.NONE
    private lateinit var page: LinearLayout
    private lateinit var scrolled: LinearLayout
    private lateinit var header: View
    /** What is on show, the first of [pictures]: [preview], or [video] in its place. */
    private lateinit var shown: View
    private lateinit var preview: StickerPreview
    private var video: ClipView? = null
    private lateinit var folders: LinearLayout
    /** Empty until the picture is known to be a still one. */
    private lateinit var designRows: LinearLayout
    private lateinit var shapeRows: LinearLayout
    private var cut: StickerCut = StickerCut.Whole
    private var topText = ""
    private var bottomText = ""
    private lateinit var words: EditText
    private val styleListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showDesign() }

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

    override fun onPause() {
        super.onPause()
        video?.player?.pause()
    }

    override fun onResume() {
        super.onResume()
        video?.play()
    }

    override fun onDestroy() {
        video?.player?.release()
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
        preview = StickerPreview(context, ::onCut)
        if (pictures.size == 1 && Stickers.isVideo(context, pictures[0])) video = ClipView(context, pictures[0])
        shown = (video ?: preview).apply { layoutParams = fullWidth(dp(PREVIEW_DP)) }
        addView(ScrollView(context).apply {
            scrolled = column {
                setPadding(dp(16), dp(4), dp(16), dp(16))
                designRows = column()
                addView(designRows)
                addView(titledSection(R.string.sticker_folder, R.string.sticker_folder_desc, topDp = 12))
                folders = row()
                addView(HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(folders)
                })
                showFolders()
                addView(titledSection(R.string.sticker_words, R.string.sticker_words_desc, topDp = 14))
                words = stickerWordsField().apply { background = roundedBox(uiColor(R.color.key_bg), 22) }
                addView(words)
            }
            addView(scrolled)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** In sight while the words are written; on a phone on its side it would leave no room for them above the keyboard. */
    private fun placeTop() {
        val holder = if (resources.configuration.screenHeightDp >= 600) page else scrolled
        for ((i, view) in listOf(header, shown).withIndex()) {
            (view.parent as? ViewGroup)?.removeView(view)
            holder.addView(view, i)
        }
    }

    private fun readFirst() = if (video != null) readVideo() else readPicture()

    private fun readVideo() = Thread {
        val length = durationMs(this, pictures[0], "video/")
        val hasSound = durationMs(this, pictures[0], "audio/") > 0
        // With no length there is nothing to choose, and adding it will say so.
        runOnUiThread { if (!isDestroyed && length > 0) addClipRows(length, hasSound) }
    }.start()

    private fun addClipRows(durationMs: Int, hasSound: Boolean) = with(designRows) {
        val video = video ?: return@with
        val most = minOf(VideoClip.MAX_MS, durationMs)
        video.clip = video.clip.copy(lengthMs = minOf(VideoClip.DEFAULT_MS, most), withSound = hasSound)
        val shapes = listOf(false to getString(R.string.sticker_shape_whole), true to getString(R.string.sticker_shape_square))
        addView(choiceButtons(shapes, false, radiusDp = 20) { video.clip = video.clip.copy(square = it) }.apply { setPadding(0, dp(8), 0, 0) })
        addView(clipSliders(durationMs, most, video.clip.lengthMs) { fromMs, lengthMs ->
            video.clip = video.clip.copy(fromMs = fromMs, lengthMs = lengthMs)
        })
        if (!hasSound) return@with
        val sound = materialSwitch(true) { video.clip = video.clip.copy(withSound = it) }
        addView(withButton(column {
            addView(rowTitle(getString(R.string.clip_sound)))
            addView(rowSubtitle(getString(R.string.clip_sound_desc)))
            layoutParams = stretched()
        }, sound).apply {
            setPadding(0, dp(12), 0, 0)
            setOnClickListener { sound.toggle() }
        })
    }

    private fun readPicture() = Thread {
        val picture = try {
            Stickers.preview(this, pictures[0])
        } catch (_: Throwable) {
            // Adding it will say so.
            null
        }
        runOnUiThread {
            if (isDestroyed || picture == null) return@runOnUiThread
            preview.picture = picture.bitmap
            when {
                pictures.size > 1 -> Unit
                picture.movesAs != null -> designRows.addView(rowSubtitle(getString(R.string.sticker_text_still_only)))
                else -> addDesignRows()
            }
        }
    }.start()

    private fun addDesignRows() = with(designRows) {
        shapeRows = column()
        addView(shapeRows)
        showShape(Shape.WHOLE)
        addView(segmentedSelector(KiboPrefs.STICKER_BORDER_PCT, listOf(
            0 to getString(R.string.sticker_border_none),
            3 to getString(R.string.sticker_border_thin),
            6 to getString(R.string.sticker_border_thick)
        )).apply { layoutParams = fullWidth().apply { topMargin = dp(6) } })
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

    private enum class Shape(val label: Int, val hint: Int?) {
        WHOLE(R.string.sticker_shape_whole, null),
        SQUARE(R.string.sticker_shape_square, R.string.sticker_shape_drag),
        ROUND(R.string.sticker_shape_round, R.string.sticker_shape_drag),
        BY_HAND(R.string.sticker_shape_by_hand, R.string.sticker_shape_draw)
    }

    /** Starts over with [shape], also when it is the one already picked. */
    private fun showShape(shape: Shape) {
        cut = when (shape) {
            Shape.WHOLE, Shape.BY_HAND -> StickerCut.Whole
            Shape.SQUARE, Shape.ROUND -> StickerCut.Frame(round = shape == Shape.ROUND)
        }
        setDrawing(shape == Shape.BY_HAND)
        shapeRows.removeAllViews()
        shapeRows.addView(evenRows(
            Shape.entries.map { choiceButton(getString(it.label), it == shape) { showShape(it) } }, perRow = Shape.entries.size
        ).single().apply { setPadding(0, dp(8), 0, dp(4)) })
        if (shape.hint != null) shapeRows.addView(rowSubtitle(getString(shape.hint), bottomDp = 4))
        showDesign()
    }

    private fun onCut(picked: StickerCut) {
        cut = picked
        if (preview.drawing) setDrawing(false)
        showDesign()
    }

    private fun setDrawing(drawing: Boolean) {
        preview.drawing = drawing
        preview.layoutParams = preview.layoutParams.apply { height = dp(if (drawing) DRAWING_DP else PREVIEW_DP) }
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
            showDesign()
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

    private fun design() = StickerDesign(cut, KiboPrefs.STICKER_BORDER_PCT.get(this), StickerCaption.of(this, topText, bottomText))

    private fun showDesign() {
        // Nothing in the way of the finger that draws.
        preview.design = if (preview.drawing) StickerDesign() else design()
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

    private fun addAll(button: Button) {
        button.isEnabled = false
        // Playing it would take a decoder from the work.
        video?.player?.release()
        addStickersAndFinish(
            pictures, folder, if (pictures.size == 1) design() else StickerDesign(), StickerWords.parse(words.text.toString()), tellIfDone = intent.action != null,
            clip = video?.clip ?: VideoClip()
        ) { done -> button.text = getString(R.string.percent, (done * 100).toInt()) }
    }

    companion object {
        private const val PREVIEW_DP = 200
        private const val DRAWING_DP = 320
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
    design: StickerDesign = StickerDesign(),
    words: List<String> = emptyList(),
    tellIfDone: Boolean = false,
    clip: VideoClip = VideoClip(),
    onProgress: (Float) -> Unit = {}
) = Thread {
    var silenced = false
    val refused = pictures.asReversed().count { picture ->
        try {
            val complete = Stickers.add(this, picture, folder, design, words, clip) { runOnUiThread { onProgress(it) } }
            if (!complete) silenced = true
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
            silenced -> texts.getString(R.string.sticker_sound_not_read)
            tellIfDone -> texts.getString(R.string.stickers_added)
            else -> null
        }
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }
}.start()
