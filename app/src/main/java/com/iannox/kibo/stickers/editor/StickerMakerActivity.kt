package com.iannox.kibo.stickers.editor

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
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
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.clipboard.askClip
import com.iannox.kibo.emoji.askEmoji
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerMaking
import com.iannox.kibo.stickers.StickerPickerActivity
import com.iannox.kibo.stickers.StickerProject
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.LayerPicture
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerClip
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerPhoto
import com.iannox.kibo.stickers.design.TextFill
import com.iannox.kibo.stickers.stickerWordsField
import com.iannox.kibo.ui.AppLanguage
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.pickMedia
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.wrapped
import java.io.File
import java.io.IOException

/** Makes stickers of the pictures or videos it is opened with, by [StickerPickerActivity] or by another app: all of them in the ways of a [StickerDraft] at once. */
class StickerMakerActivity : Activity() {
    private var pictures: List<Uri> = emptyList()
    /** Those it was opened with, that [pictures] may be a collage of. */
    private var separate: List<Uri> = emptyList()
    /** The collage of them, once made. */
    private var collage: Uri? = null
    /** As the user left it, going back to [separate]. */
    private var arranged: Collage? = null
    private var folder = StickerFolders.NONE
    private lateinit var page: LinearLayout
    private lateinit var scrolled: LinearLayout
    private lateinit var header: View
    /** The one of [pictures] on show. */
    private lateinit var sample: Uri
    /** It, as [draft] has it. */
    private lateinit var shown: FrameLayout
    /** All of them, if there are more. */
    private var strip: StickerStrip? = null
    private lateinit var addButton: Button
    private lateinit var preview: StickerPreview
    private lateinit var draft: StickerDraft
    /** Plays behind [preview], which draws each of its frames. */
    private var video: VideoFrames? = null
    private var played: StickerClip? = null
    /** What the video being asked about plays in. */
    private var asked: ClipPlayer? = null
    /** On show while a video becomes a layer, or the pictures a collage: given up once this is another one. */
    @Volatile
    private var working: AlertDialog? = null
    private var onScreen = false
    /** To make them into one sticker, or each into its own: empty if they can not be one. */
    private lateinit var ways: LinearLayout
    private lateinit var folders: LinearLayout
    /** Empty until what is on show is read. */
    private lateinit var tabs: LinearLayout
    private var section: StickerSection? = null
    private lateinit var words: EditText
    /** The user's sticker this one starts from. */
    private var edited: String? = null
    /** How it was made, if that was kept. */
    private var project: StickerProject? = null
    /** Picked before what is on show was read, as after Android closed Kibo behind the picker. */
    private var waiting: StickerLayer? = null
    /** Whether [video] is not what it sounds like. */
    private var soundAdded = false
    /** The user's sticker that goes away once the new one is there. */
    private var replaced: String? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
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
        edited = pictures.singleOrNull()?.let { Stickers.own(this, it) }?.name
        edited?.let { sticker ->
            val source = StickerProjects.source(this, sticker) ?: return@let
            project = StickerProjects.read(this, sticker) ?: return@let
            pictures = listOf(KiboClipboardProvider.getUriForProject(this, source))
        }
        folder = intent.getIntExtra(StickerPickerActivity.EXTRA_FOLDER, StickerFolders.NONE)
        separate = pictures
        startWith(pictures)
    }

    /** From nothing, also if others were being made into stickers. */
    private fun startWith(pictures: List<Uri>) {
        this.pictures = pictures
        video?.player?.release()
        video = null
        played = null
        section = null
        strip = null
        // One that does not move, if there is any: what makes it move does so to the others too.
        sample = pictures.find { !Stickers.seemsMoving(this, it) } ?: pictures[0]
        draft = StickerDraft(this).apply {
            // One of the user's has its border already, and many are most often added as they are.
            if (edited != null || pictures.size > 1) design = StickerDesign.PLAIN
            onChange = ::showDraft
        }
        val written = if (::words.isInitialized) words.text else null
        page = createContent()
        written?.let(words::setText)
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
        onScreen = false
        (asked ?: video?.player)?.pause()
    }

    override fun onResume() {
        super.onResume()
        onScreen = true
        asked?.resume() ?: play()
    }

    override fun onDestroy() {
        video?.player?.release()
        asked?.release()
        working?.dismiss()
        working = null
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
            addButton = accentPill(getString(R.string.add), ::addAll).apply {
                // Before a project is open, it would add the picture as it was.
                isEnabled = false
            }
            addView(addButton)
        }
        preview = StickerPreview(context, draft, ::showLayer) { section?.refresh() }.apply {
            // Over the video, which only it is there to show.
            setBackgroundColor(uiColor(R.color.kb_background))
            contentDescription = getString(R.string.sticker_preview)
        }
        shown = FrameLayout(context).apply {
            layoutParams = fullWidth(dp(PREVIEW_DP))
            if (Stickers.isVideo(context, sample)) {
                video = VideoFrames(context, sample) { preview.picture = it }.also { addView(it, FrameLayout.LayoutParams(1, 1)) }
            }
            preview.player = video?.player
            addView(preview, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        addView(ScrollView(context).apply {
            scrolled = column {
                setPadding(dp(16), dp(4), dp(16), dp(16))
                ways = column()
                addView(ways)
                showWays()
                if (pictures.size > 1) addStrip()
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

    private fun showWays() {
        if (separate.size !in Collage.SCENES) return
        // Not there until it is read.
        arranged = draft.collage ?: arranged
        val shown = if (pictures == separate) Way.APART else if (arranged?.inTurn == true) Way.SCENES else Way.COLLAGE
        ways.removeAllViews()
        ways.addView(choiceButtons(Way.entries.filter { separate.size in it.sizes }.map { it to getString(it.label) }, shown, radiusDp = 20) {
            if (it == Way.APART) {
                arranged = draft.collage ?: arranged
                startWith(separate)
            } else {
                putTogether(inTurn = it == Way.SCENES)
            }
        }.apply { setPadding(0, dp(8), 0, dp(4)) })
    }

    /** What to make of a few pictures. */
    private enum class Way(val label: Int, val sizes: IntRange) {
        APART(R.string.collage_apart, Collage.SCENES),
        COLLAGE(R.string.collage_one, Collage.SIZES),
        SCENES(R.string.collage_scenes, Collage.SCENES)
    }

    private fun putTogether(inTurn: Boolean) {
        collage?.let {
            arranged = (draft.collage ?: arranged)?.shown(inTurn)
            return startWith(listOf(it))
        }
        video?.player?.pause()
        val dialog = startWorking(if (inTurn) R.string.scenes_working else R.string.collage_working) { showWays() }
        Thread {
            val made = try {
                val cells = separate.mapIndexed { i, picture ->
                    fun tell(done: Float) = tellWorking(dialog, (i + done) / separate.size)
                    tell(0f)
                    if (Stickers.isVideo(this, picture)) cellOf(Collage.Cell.Source(picture, StickerClip()), ::tell)
                    else Collage.Cell(Stickers.layerPicture(this, picture))
                }
                Collage(Collage.timed(cells)).shown(inTurn).let { it to it.keep(this) }
            } catch (_: Throwable) {
                null
            }
            runOnUiThread {
                if (isDestroyed || working !== dialog) return@runOnUiThread
                stopWorking()
                if (made == null) {
                    showWays()
                    return@runOnUiThread tellNotRead()
                }
                val (whole, file) = made
                collage = file
                arranged = whole
                startWith(listOf(file))
            }
        }.start()
    }

    /** Of a part of a video. Not for the main thread. */
    private fun cellOf(source: Collage.Cell.Source, onProgress: (Float) -> Unit) = Collage.Cell(
        Stickers.layerVideo(this, source.video, source.clip, onProgress), sound = Stickers.layerSound(this, source.video, source.clip), source = source
    )

    private fun askCellPart(cell: Int) {
        val draft = draft
        val source = draft.collage?.cells?.getOrNull(cell)?.source ?: return
        askPart(source.video, R.string.collage_part, source.clip) { clip ->
            val dialog = startWorking(R.string.collage_part_working)
            Thread {
                val made = try {
                    cellOf(Collage.Cell.Source(source.video, clip)) { tellWorking(dialog, it) }
                } catch (_: Throwable) {
                    null
                }
                runOnUiThread {
                    if (isDestroyed || working !== dialog) return@runOnUiThread
                    stopWorking()
                    if (made == null) return@runOnUiThread tellNotRead()
                    // Its place may be another one, if it was swapped before the question came up.
                    draft.collage = draft.collage?.run {
                        val i = cells.indexOfFirst { it.source === source }
                        // Seen for as long as the part goes on, if there is room for it.
                        val lastsMs = made.picture.durationMs.coerceIn(Collage.MIN_SCENE_MS, longestMs(i.coerceAtLeast(0)))
                        with(i) { copy(picture = made.picture, sound = made.sound, source = made.source, lastsMs = lastsMs) }
                    }
                    section?.refresh()
                }
            }.start()
        }
    }

    private fun LinearLayout.addStrip() {
        val strip = StickerStrip(context, draft).also { strip = it }
        addView(rowSubtitle(getString(R.string.stickers_together), bottomDp = 8))
        addView(strip)
        Thread {
            for (picture in pictures) {
                if (isDestroyed) return@Thread
                val (thumbnail, moves) = Stickers.thumbnail(context, picture) ?: continue
                runOnUiThread { strip.add(thumbnail, moves) }
            }
        }.start()
    }

    private fun LinearLayout.addOriginalRow() {
        val original = edited ?: return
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
        val source = sample
        val draft = draft
        val isVideo = Stickers.isVideo(this, source)
        // Adding what can not be read will say so.
        val length = if (isVideo) durationMs(this, source, "video/") else 0
        val design = project?.design?.readable()
        val sound = edited?.let { StickerProjects.sound(this, it) }
        val hasSound = when {
            sound != null -> sound.file != null
            isVideo -> durationMs(this, source, "audio/") > 0
            else -> Stickers.own(this, source)?.let(StickerSounds::of)?.exists() == true
        }
        val collage = try {
            if (!Collage.isOne(this, source)) null
            // A sound taken away from the sticker is no longer heard.
            else arranged ?: Collage.open(this, source)?.run { if (sound != null && sound.file == null) hearing(-1) else this }
        } catch (_: Throwable) {
            null
        }
        val still = try {
            if (isVideo || collage != null) null else Stickers.preview(this, source)
        } catch (_: Throwable) {
            null
        }
        val moving = if (collage != null) shown(collage, draft) else try {
            if (still?.movesAs == null) null else Stickers.moving(this, source)
        } catch (_: Throwable) {
            null
        }
        runOnUiThread {
            // The user may have gone from many stickers to one meanwhile.
            if (isDestroyed || draft !== this.draft) return@runOnUiThread
            addButton.isEnabled = true
            draft.soundAdded = sound?.isAdded == true && sound.file != null
            draft.collage = collage
            design?.let { draft.design = it }
            soundAdded = sound?.isAdded == true
            if (moving != null && moving.durationMs > 0) {
                draft.motion = StickerDraft.Motion(moving.durationMs, hasSound || collage?.heard?.isNotEmpty() == true, showsOrder = moving.goesBack)
                draft.clip = project?.clip ?: StickerClip(lengthMs = StickerClip.ALL_MS)
                preview.moving = moving
            } else if (length > 0) {
                draft.motion = StickerDraft.Motion(length, hasSound, showsOrder = false)
                draft.clip = project?.clip ?: StickerClip(lengthMs = minOf(StickerClip.DEFAULT_MS, length), withSound = hasSound)
            } else {
                if (collage != null) preview.moving = moving else preview.picture = still?.bitmap ?: return@runOnUiThread
                project?.clip?.let(draft::moveStill)
            }
            show(when {
                // One made before is most often opened again for what is written on it.
                draft.design.layers.isNotEmpty() -> Tab.LAYERS
                collage != null -> Tab.COLLAGE
                pictures.size > 1 && StickerTemplates.all(this).isNotEmpty() -> Tab.TEMPLATES
                else -> Tab.SHAPE
            })
            waiting?.let(::addLayer)
            waiting = null
        }
    }.start()

    /** As [draft] has it at each moment. */
    private fun shown(collage: Collage, draft: StickerDraft) =
        MovingPicture.of(collage.width, collage.height, collage.durationMs) { canvas, ms ->
            draft.collage?.run { draw(canvas, ms, alone = if (inTurn) draft.cell else -1) }
        }

    private enum class Tab(val label: Int) {
        COLLAGE(R.string.sticker_tab_collage),
        SHAPE(R.string.sticker_tab_shape),
        LAYERS(R.string.sticker_tab_layers),
        TONE(R.string.sticker_tab_tone),
        EFFECT(R.string.sticker_tab_effect),
        MOTION(R.string.sticker_tab_motion),
        TEMPLATES(R.string.sticker_tab_templates)
    }

    private fun show(tab: Tab) {
        // Only there is it clear what a finger does to the one picked.
        if (tab != Tab.LAYERS) draft.picked = -1
        if (tab != Tab.SHAPE) {
            draft.drawing = false
            draft.rubbing = false
        }
        draft.arranging = tab == Tab.COLLAGE
        val section = when (tab) {
            Tab.COLLAGE -> StickerCollageSection(this, draft, ::askCellPart)
            Tab.SHAPE -> StickerShapeSection(this, draft)
            Tab.LAYERS -> StickerLayersSection(this, draft, ask)
            Tab.TONE -> StickerToneSection(this, draft)
            Tab.EFFECT -> StickerEffectSection(this, draft, ask::forEmoji)
            Tab.MOTION -> StickerMotionSection(this, draft)
            Tab.TEMPLATES -> StickerTemplatesSection(this, draft) { preview.picture }
        }.also { this.section = it }
        // Each of many that move is of its own length, and has a part of its own to choose.
        val hasMotion = pictures.size == 1 || draft.motion?.isStill != false
        val names = Tab.entries.filter {
            when (it) {
                Tab.COLLAGE -> draft.collage != null
                Tab.MOTION -> hasMotion
                else -> true
            }
        }.map { it to getString(if (it == Tab.COLLAGE && draft.collage?.inTurn == true) R.string.sticker_tab_scenes else it.label) }
        tabs.removeAllViews()
        tabs.addView(column {
            setPadding(0, dp(8), 0, dp(12))
            // In a single row, the longest names of so many would be too small to read.
            if (names.size > 5) evenRows(names.map { (one, name) -> choiceButton(name, one == tab) { show(one) } }, perRow = if (names.size > 6) 4 else 3).forEach(::addView)
            else addView(choiceButtons(names, tab, radiusDp = 20, heightDp = 44, onPick = ::show))
        })
        tabs.addView(section.view)
    }

    private fun showLayer(index: Int) {
        val layers = section as? StickerLayersSection
        if (layers != null) return layers.pick(index)
        draft.picked = index
        show(Tab.LAYERS)
    }

    private fun showDraft() {
        val collage = draft.collage
        if (collage != null && preview.moving?.run { width == collage.width && height == collage.height && durationMs == collage.durationMs } == false) {
            preview.moving = shown(collage, draft)
        }
        preview.invalidate()
        strip?.follow()
        val height = dp(if (draft.drawing || draft.rubbing || draft.inking || draft.arranging) DRAWING_DP else PREVIEW_DP)
        if (shown.layoutParams.height != height) shown.layoutParams = shown.layoutParams.apply { this.height = height }
        if (draft.clip != played) play()
    }

    private fun play() {
        val player = video?.player ?: return
        val length = draft.motion?.durationMs ?: return
        // It would sound with nothing on show, or take a decoder from what is being asked about or made.
        if (!onScreen || asked != null || working != null) return
        val clip = draft.clip
        played = clip
        player.setSound(clip.withSound && !soundAdded)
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

    private val ask = object : StickerLayersSection.Ask {
        override fun forEmoji(onPick: (String) -> Unit) = askEmoji(R.string.sticker_emoji_pick, onPick = onPick)

        override fun forPicture(kind: StickerPhoto.Kind) {
            if (kind == StickerPhoto.Kind.STICKER) return askSticker { addLayer(Uri.fromFile(File(Stickers.folder(this@StickerMakerActivity), it)), kind) }
            val isVideo = kind == StickerPhoto.Kind.VIDEO
            pickMedia(if (isVideo) "video/*" else "image/*", if (isVideo) REQ_VIDEO_LAYER else REQ_LAYER)
        }

        override fun forTextPhoto() = pickMedia("image/*", REQ_TEXT_PHOTO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val picked = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_LAYER -> addLayer(picked, StickerPhoto.Kind.PHOTO)
            REQ_VIDEO_LAYER -> askVideoLayer(picked)
            REQ_TEXT_PHOTO -> fillText(picked)
        }
    }

    /** Fills the letters of the text picked with [photo]. */
    private fun fillText(photo: Uri) = Thread {
        val picture = try {
            Stickers.fillPicture(this, photo)
        } catch (_: Throwable) {
            null
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (picture == null) return@runOnUiThread tellNotRead()
            draft.changeText { copy(look = look.copy(fill = TextFill.Photo(picture))) }
            (section as? StickerLayersSection)?.show()
        }
    }.start()

    private fun askVideoLayer(video: Uri) {
        val lasts = draft.lastsMs.takeIf { draft.motion?.isStill == false }
        askPart(video, R.string.layer_video_part, StickerClip(lengthMs = lasts ?: StickerClip.DEFAULT_MS, withSound = false)) { addVideoLayer(video, it) }
    }

    /** At first as in [first]. */
    private fun askPart(video: Uri, title: Int, first: StickerClip, onPick: (StickerClip) -> Unit) = Thread {
        val length = durationMs(this, video, "video/")
        runOnUiThread {
            // Its button may be touched twice before the question comes up.
            if (isDestroyed || asked != null) return@runOnUiThread
            if (length <= 0) return@runOnUiThread tellNotRead()
            this.video?.player?.pause()
            val player = askClip(video, length, title, first, onClose = {
                asked = null
                play()
            }, onPick)
            asked = player
            if (!onScreen) player.pause()
        }
    }.start()

    private fun addVideoLayer(video: Uri, clip: StickerClip) {
        val dialog = startWorking(R.string.layer_video_working)
        addLayer(StickerPhoto.Kind.VIDEO, dialog) { Stickers.layerVideo(this, video, clip) { tellWorking(dialog, it) } }
    }

    private fun startWorking(title: Int, onCancel: () -> Unit = {}) = AlertDialog.Builder(this)
        .setTitle(getString(title))
        .setMessage(getString(R.string.percent, 0))
        .setNegativeButton(getString(R.string.cancel)) { _, _ ->
            stopWorking()
            onCancel()
        }
        .setCancelable(false)
        .showStyled()
        .also { working = it }

    /** From the thread at work, which stops there once [dialog] is closed. */
    private fun tellWorking(dialog: AlertDialog, done: Float) {
        if (working !== dialog) throw IOException("Cancelled")
        runOnUiThread { dialog.setMessage(getString(R.string.percent, (done * 100).toInt())) }
    }

    private fun stopWorking() {
        working?.dismiss()
        working = null
        play()
    }

    private fun addLayer(picture: Uri, kind: StickerPhoto.Kind) = addLayer(kind) { Stickers.layerPicture(this, picture) }

    /** Given up if [dialog], which tells of it, is closed. */
    private fun addLayer(kind: StickerPhoto.Kind, dialog: AlertDialog? = null, read: () -> LayerPicture) = Thread {
        val picture = try {
            read()
        } catch (_: Throwable) {
            null
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (dialog != null) {
                if (working !== dialog) return@runOnUiThread
                stopWorking()
            }
            if (picture == null) return@runOnUiThread tellNotRead()
            val layer = StickerLayer(StickerPhoto(picture, kind))
            if (section == null) waiting = layer else addLayer(layer)
        }
    }.start()

    private fun tellNotRead() = Toast.makeText(this, getString(R.string.photo_not_read), Toast.LENGTH_LONG).show()

    private fun addLayer(layer: StickerLayer) {
        if (!draft.hasRoom) return
        draft.add(layer)
        showLayer(draft.picked)
    }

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

    private fun addAll() {
        addButton.isEnabled = false
        // Another draft would take the place of the one being made.
        ways.removeAllViews()
        // Playing it would take a decoder from the work.
        video?.player?.release()
        val collage = draft.collage ?: return addAll(pictures)
        Thread {
            val made = try {
                collage.keep(this)
            } catch (_: IOException) {
                null
            }
            runOnUiThread {
                if (made != null) return@runOnUiThread addAll(listOf(made))
                addButton.isEnabled = true
                showWays()
                tellNotRead()
            }
        }.start()
    }

    private fun addAll(pictures: List<Uri>) {
        addStickersAndFinish(
            pictures, folder, draft.finished(), StickerWords.parse(words.text.toString()), tellIfDone = intent.action != null,
            clip = if (pictures.size > 1) draft.pace() else draft.clip.takeIf { draft.motion != null }, replaced = replaced, edited = edited
        ) { done -> addButton.text = getString(R.string.percent, (done * 100).toInt()) }
    }

    companion object {
        private const val PREVIEW_DP = 230
        private const val DRAWING_DP = 320
        private const val REQ_LAYER = 1
        private const val REQ_VIDEO_LAYER = 2
        private const val REQ_TEXT_PHOTO = 3

        /** Puts Kibo among the apps a picture can be shared to and a pack of stickers opened with, or takes it away. */
        fun syncSharing(context: Context) {
            val state = if (StickerSettings.STICKER_SHARE.get(context)) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            // Their names in the manifest, which do not follow the application id.
            for (name in listOf("ShareStickers", "OpenStickers")) context.packageManager.setComponentEnabledSetting(
                ComponentName(context, "com.iannox.kibo.$name"), state, PackageManager.DONT_KILL_APP
            )
        }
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
    /** Of many, the pace. */
    clip: StickerClip? = null,
    /** One of the user's stickers, to delete once it is made again. */
    replaced: String? = null,
    edited: String? = null,
    onProgress: (Float) -> Unit = {}
) = Thread {
    var silenced = false
    // The first one is added last, to come before the others.
    val refused = pictures.asReversed().withIndex().count { (i, picture) ->
        fun tell(done: Float) = runOnUiThread { onProgress((i + done) / pictures.size) }
        try {
            val wanted = if (pictures.size == 1 || clip == null) clip else StickerClip.paced(Stickers.clipOf(this, picture), clip)
            val complete = StickerMaking(this, picture, folder, design, words, wanted, edited, ::tell).make()
            if (!complete) silenced = true
            tell(1f)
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
