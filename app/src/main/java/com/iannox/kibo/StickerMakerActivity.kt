package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Makes stickers of the pictures or videos it is opened with, by [StickerPickerActivity] or by another app: a single one can be changed in every way of a [StickerDraft]. */
class StickerMakerActivity : Activity() {
    private var pictures: List<Uri> = emptyList()
    private var folder = StickerFolders.NONE
    private lateinit var page: LinearLayout
    private lateinit var scrolled: LinearLayout
    private lateinit var header: View
    /** The first of [pictures], as [draft] has it. */
    private lateinit var shown: FrameLayout
    private lateinit var preview: StickerPreview
    private lateinit var draft: StickerDraft
    /** Plays behind [preview], which draws each of its frames. */
    private var video: VideoFrames? = null
    private var played: StickerClip? = null
    private lateinit var folders: LinearLayout
    /** Empty until what is on show is read, or if there are more to add. */
    private lateinit var tabs: LinearLayout
    private var section: StickerSection? = null
    private lateinit var words: EditText
    /** The user's sticker that goes away once the new one is there. */
    private var replaced: String? = null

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
        draft = StickerDraft(this).apply {
            // One of the user's has its border already.
            if (pictures.size == 1 && Stickers.own(this@StickerMakerActivity, pictures[0]) != null) design = StickerDesign.PLAIN
            onChange = ::showDraft
        }
        folder = intent.getIntExtra(StickerPickerActivity.EXTRA_FOLDER, StickerFolders.NONE)
        page = createContent()
        placeTop()
        setContentView(page)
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
        play()
    }

    override fun onDestroy() {
        video?.player?.release()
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
        preview = StickerPreview(context, draft, ::showLayer) { section?.refresh() }.apply {
            // Over the video, which only it is there to show.
            setBackgroundColor(uiColor(R.color.kb_background))
            contentDescription = getString(R.string.sticker_preview)
        }
        shown = FrameLayout(context).apply {
            layoutParams = fullWidth(dp(PREVIEW_DP))
            if (pictures.size == 1 && Stickers.isVideo(context, pictures[0])) {
                video = VideoFrames(context, pictures[0]) { preview.picture = it }.also { addView(it, FrameLayout.LayoutParams(1, 1)) }
            }
            preview.player = video?.player
            addView(preview, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        addView(ScrollView(context).apply {
            scrolled = column {
                setPadding(dp(16), dp(4), dp(16), dp(16))
                tabs = column()
                addView(tabs)
                addOriginalRow()
                addView(titledSection(R.string.sticker_folder, R.string.sticker_folder_desc, topDp = 12))
                folders = row()
                addView(HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(folders)
                })
                showFolders()
                addView(titledSection(R.string.sticker_words, R.string.sticker_words_desc, topDp = 14))
                words = stickerWordsField(fill = R.color.key_bg)
                addView(words)
            }
            addView(scrolled)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private fun LinearLayout.addOriginalRow() {
        val original = pictures.singleOrNull()?.let { Stickers.own(context, it) }?.name ?: return
        val keep = materialSwitch(true) { on ->
            replaced = if (on) null else original
            if (!on && words.text.isBlank()) words.setText(StickerWords.of(context, original).joinToString(", "))
        }
        addView(toggleRow(R.string.sticker_keep_original, R.string.sticker_keep_original_desc, keep).apply { setPadding(0, dp(12), 0, 0) })
    }

    /** In sight while the words are written; on a phone on its side it would leave no room for them above the keyboard. */
    private fun placeTop() {
        val holder = if (resources.configuration.screenHeightDp >= 700) page else scrolled
        for ((i, view) in listOf(header, shown).withIndex()) {
            (view.parent as? ViewGroup)?.removeView(view)
            holder.addView(view, i)
        }
    }

    private fun readFirst() = Thread {
        val source = pictures[0]
        val isVideo = Stickers.isVideo(this, source)
        // Adding what can not be read will say so.
        val length = if (isVideo) durationMs(this, source, "video/") else 0
        val hasSound = if (isVideo) durationMs(this, source, "audio/") > 0 else Stickers.own(this, source)?.let(Stickers::soundOf)?.exists() == true
        val still = try {
            if (isVideo && pictures.size == 1) null else Stickers.preview(this, source)
        } catch (_: Throwable) {
            null
        }
        val moving = try {
            if (still?.movesAs == null) null else Stickers.moving(this, source)
        } catch (_: Throwable) {
            null
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (moving != null && moving.durationMs > 0) {
                draft.motion = StickerDraft.Motion(moving.durationMs, hasSound, showsOrder = moving.goesBack)
                draft.clip = StickerClip(lengthMs = StickerClip.ALL_MS)
                preview.moving = moving
            } else if (length > 0) {
                draft.motion = StickerDraft.Motion(length, hasSound, showsOrder = false)
                draft.clip = StickerClip(lengthMs = minOf(StickerClip.DEFAULT_MS, length), withSound = hasSound)
            } else {
                preview.picture = still?.bitmap ?: return@runOnUiThread
            }
            if (pictures.size == 1) show(Tab.SHAPE)
        }
    }.start()

    private enum class Tab(val label: Int) {
        SHAPE(R.string.sticker_tab_shape),
        LAYERS(R.string.sticker_tab_layers),
        TONE(R.string.sticker_tab_tone),
        MOTION(R.string.sticker_tab_motion)
    }

    private fun show(tab: Tab) {
        val motion = draft.motion
        // Only there is it clear what a finger does to the one picked.
        if (tab != Tab.LAYERS) draft.picked = -1
        if (tab != Tab.SHAPE) draft.drawing = false
        val section = when (tab) {
            Tab.SHAPE -> StickerShapeSection(this, draft)
            Tab.LAYERS -> StickerLayersSection(this, draft, ask)
            Tab.TONE -> StickerToneSection(this, draft)
            Tab.MOTION -> StickerMotionSection(this, draft, motion ?: return)
        }.also { this.section = it }
        val names = Tab.entries.filter { it != Tab.MOTION || motion != null }.map { it to getString(it.label) }
        tabs.removeAllViews()
        tabs.addView(choiceButtons(names, tab, radiusDp = 20, heightDp = 44, onPick = ::show).apply { setPadding(0, dp(8), 0, dp(12)) })
        tabs.addView(section.view)
    }

    private fun showLayer(index: Int) {
        val layers = section as? StickerLayersSection
        if (layers != null) return layers.pick(index)
        draft.picked = index
        show(Tab.LAYERS)
    }

    private fun showDraft() {
        preview.invalidate()
        val height = dp(if (draft.drawing) DRAWING_DP else PREVIEW_DP)
        if (shown.layoutParams.height != height) shown.layoutParams = shown.layoutParams.apply { this.height = height }
        if (draft.clip != played) play()
    }

    private fun play() {
        val player = video?.player ?: return
        val length = draft.motion?.durationMs ?: return
        val clip = draft.clip
        played = clip
        player.setSound(clip.withSound)
        player.play(clip.fromMs, clip.sourceLengthMs(clip.count(length.toLong())), clip.speedPct)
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

    private fun askNewFolder() = askEmoji(R.string.sticker_folder_emoji) {
        folder = StickerFolders.add(this, it).id
        showFolders()
    }

    private fun askEmoji(title: Int, onPick: (String) -> Unit) {
        val grid = EmojiGridView(this)
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(title))
            .setView(ScrollView(this).apply { addView(grid) })
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
        fun pick(emoji: String) {
            onPick(emoji)
            dialog.dismiss()
        }
        grid.apply {
            setContent(EmojiData.categories(context), uiColor(R.color.key_text), uiColor(R.color.key_action_bg), "")
            tones = KiboPrefs.getEmojiTones(context)
            defaultTone = KiboPrefs.EMOJI_DEFAULT_TONE.get(context)
            this.onPick = ::pick
            onPickForm = { _, form -> pick(form) }
        }
    }

    private val ask = object : StickerLayersSection.Ask {
        override fun forEmoji(onPick: (String) -> Unit) = askEmoji(R.string.sticker_emoji_pick, onPick)

        override fun forPicture(isSticker: Boolean) {
            if (isSticker) return askSticker { addLayer(Uri.fromFile(File(Stickers.folder(this@StickerMakerActivity), it)), isSticker = true) }
            val picker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Intent(MediaStore.ACTION_PICK_IMAGES)
            else Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(picker.setType("image/*"), REQ_LAYER)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_LAYER && resultCode == RESULT_OK) data?.data?.let { addLayer(it, isSticker = false) }
    }

    private fun addLayer(picture: Uri, isSticker: Boolean) = Thread {
        val read = try {
            Stickers.preview(this, picture, LAYER_PX).bitmap
        } catch (_: Throwable) {
            null
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (read == null) return@runOnUiThread Toast.makeText(this, getString(R.string.photo_not_read), Toast.LENGTH_LONG).show()
            if (!draft.hasRoom) return@runOnUiThread
            draft.add(StickerLayer(StickerPhoto(read, isSticker)))
            showLayer(draft.picked)
        }
    }.start()

    private fun askSticker(onPick: (String) -> Unit) {
        val thumbnails = Thumbnails(Stickers.folder(this), kept = 1)
        lateinit var dialog: AlertDialog
        val tiles = Stickers.all(this, StickerFolders.NONE).mapIndexed { i, name ->
            ImageView(this).apply {
                contentDescription = getString(R.string.sticker_number, i + 1)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = rippleBackground(12, uiColor(R.color.key_action_bg))
                thumbnails.show(name, this)
                setOnClickListener {
                    onPick(name)
                    dialog.dismiss()
                }
            }
        }
        if (tiles.isEmpty()) return Toast.makeText(this, getString(R.string.layer_no_stickers), Toast.LENGTH_LONG).show()
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.layer_pick_sticker))
            .setView(ScrollView(this).apply {
                addView(column {
                    setPadding(dp(20), dp(8), dp(20), 0)
                    evenRows(tiles, perRow = 4, heightDp = 70).forEach(::addView)
                })
            })
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun addAll(button: Button) {
        button.isEnabled = false
        // Playing it would take a decoder from the work.
        video?.player?.release()
        addStickersAndFinish(
            pictures, folder, if (pictures.size == 1) draft.finished() else StickerDesign.PLAIN, StickerWords.parse(words.text.toString()),
            tellIfDone = intent.action != null, clip = draft.clip.takeIf { pictures.size == 1 && draft.motion != null }, replaced = replaced
        ) { done -> button.text = getString(R.string.percent, (done * 100).toInt()) }
    }

    companion object {
        private const val PREVIEW_DP = 230
        private const val DRAWING_DP = 320
        private const val REQ_LAYER = 1
        /** Of a picture over the sticker, which rarely fills it. */
        private const val LAYER_PX = 768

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
    design: StickerDesign = StickerDesign.PLAIN,
    words: List<String> = emptyList(),
    tellIfDone: Boolean = false,
    clip: StickerClip? = null,
    /** One of the user's stickers, to delete once it is made again. */
    replaced: String? = null,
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
    if (refused == 0 && !silenced && replaced != null) Stickers.delete(this, listOf(replaced))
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
