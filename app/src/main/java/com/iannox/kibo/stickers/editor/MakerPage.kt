package com.iannox.kibo.stickers.editor

import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.stickers.SoundPicker
import com.iannox.kibo.stickers.SoundTune
import com.iannox.kibo.stickers.StickerDrafts
import com.iannox.kibo.stickers.StickerProject
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.StickerTemplates
import com.iannox.kibo.stickers.StickerWords
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.addStickersAndFinish
import com.iannox.kibo.stickers.design.Collage
import com.iannox.kibo.stickers.design.MovingPicture
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.MakingActivity
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.detached
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.toggleRow
import java.io.File

/**
 * Makes stickers of [pictures], all of them in the ways of a [draft] at once. When others are to be made instead,
 * as a collage of them, another page takes its place with nothing left of this one but the [lasting] parts.
 */
internal class MakerPage(
    private val activity: MakingActivity,
    private val pictures: List<Uri>,
    private val lasting: Lasting,
    private val canPlay: () -> Boolean
) {
    class Lasting(
        val source: MakerSource, val draftId: String, val collages: CollageMaker, val layers: LayerPicker, val sounds: SoundPicker, val folders: FolderChoice, val words: EditText,
        /** To add to the sticker at once: what another app shared. */
        val sound: File?
    )

    @Volatile
    private var isClosed = false
    /** Playing a sound or a video would take a decoder from the work. */
    private var isAdding = false
    private fun mayPlay() = !isAdding && !isClosed && canPlay()

    private val source = lasting.source
    private val collages = lasting.collages
    private val isOfMany = pictures.size > 1

    /** The one on show. One that does not move, if there is any: what makes it move does so to the others too. */
    private val sample = pictures.find { !Stickers.seemsMoving(activity, it) } ?: pictures[0]
    val draft = StickerDraft(activity).apply {
        // One of the user's has its border already, and many are most often added as they are.
        if (source.edited != null || isOfMany) design = StickerDesign.PLAIN
        onChange = ::showDraft
    }

    private val preview: StickerPreview = createPreview()
    val tabs = MakerTabs(activity, draft, isOfMany, collages, lasting.layers, lasting.sounds) { preview.picture }
    private val frames = if (Stickers.isVideo(activity, sample)) VideoFrames(activity, sample) { preview.picture = it } else null
    private val video = frames?.let { MakerVideo(it.player, draft, ::mayPlay) { clip -> StickerSounds.readPart(activity, sample, clip) } }
    private val added = AddedSoundPlayer(activity, draft, ::mayPlay) { video?.play() ?: preview.restart() }
    /** All of them, if there are more. */
    private val strip = if (isOfMany) StickerStrip(activity, draft) else null
    /** The user's sticker that goes away once the new one is there. */
    private var replaced: String? = source.edited.takeIf { source.draft?.replaces == true }

    private val addButton: Button = activity.accentPill(activity.getString(R.string.add), ::addAll).apply {
        // Before a project is open, it would add the picture as it was.
        isEnabled = false
    }
    private val header = createHeader()
    private val shown = createShown()
    private val scrolled = createChoices()
    val view: LinearLayout = activity.column {
        paintPage()
        padForSystemBarsAndKeyboard()
        addView(ScrollView(context).apply { addView(scrolled) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** The sticker as it was opened, before the user changed anything. */
    private var untouched: List<Any?>? = null
    private fun made() = listOf(draft.design, draft.clip, draft.collage, draft.added)

    /** Not while it is being added, which goes on without the screen. A collage of the pictures is already something made. */
    val isUnsaved get() = addButton.isEnabled &&
        (untouched?.let { it != made() } == true || pictures != source.pictures || lasting.words.text.toString() != source.draft?.words.orEmpty())

    init {
        placeTop()
    }

    /** Once it is on the screen. */
    fun open() {
        collages.show(pictures)
        activity.inBackground({ OpenedPicture.read(activity, sample, source, collages::open) }) { opened ->
            // The user may have gone from many stickers to one meanwhile.
            if (isClosed) return@inBackground
            // Adding what can not be read will say so.
            addButton.isEnabled = true
            if (opened == null) return@inBackground
            opened.putIn(draft)
            if (opened.isRead) show(opened)
            untouched = made()
            lasting.sound?.let(::addShared)
        }
        strip?.let(::fill)
    }

    private fun addShared(sound: File) =
        activity.inBackground({ StickerSounds.measured(activity, StickerProjects.Sound(sound, isAdded = true)).takeIf { it.lengthMs > 0 } }) {
            if (it != null && !isClosed && !isOfMany) add(it)
        }

    fun add(sound: StickerProjects.Sound) {
        // One turned off before would not be heard.
        draft.clip = draft.clip.copy(withSound = true)
        draft.added = sound
        tabs.openSound()
    }

    /** Keeps it as it is now among the [StickerDrafts], off the main thread. Null if it can not be, as many at once, or is not to. */
    fun keeper(): (() -> Unit)? {
        val picture = preview.picture
        if (isOfMany || picture == null || StickerSettings.STICKER_DRAFTS.get(activity) == 0) return null
        val project = StickerProject(draft.finished(), draft.clip.takeIf { draft.motion != null }, source.project?.caption.orEmpty())
        val kept = StickerDrafts.Draft(
            project, lasting.folders.picked, lasting.words.text.toString(), source.edited, replaces = replaced != null,
            draft.added, isSilent = !draft.clip.withSound, tune = draft.clip.tune
        )
        val face = StickerTemplates.sample(project.design, picture)
        val collage = draft.collage
        return { StickerDrafts.keep(activity, lasting.draftId, kept, collage?.keep(activity) ?: sample, face) }
    }

    private fun show(opened: OpenedPicture) {
        when {
            opened.collage != null -> preview.moving = shown(opened.collage)
            opened.moving != null && opened.moving.durationMs > 0 -> preview.moving = opened.moving
            opened.still != null -> preview.picture = opened.still
        }
        tabs.open(MakerTab.first(draft, isOfMany, hasTemplates = StickerTemplates.all(activity).isNotEmpty()))
    }

    /** Another one, or none, takes its place. */
    fun close() {
        isClosed = true
        video?.release()
        added.release()
    }

    fun play() {
        // It starts the video too.
        if (!added.play()) video?.play()
    }

    fun pause() {
        added.pause()
        video?.pause()
    }

    private fun createHeader() = with(activity) {
        row {
            setPadding(dp(8), dp(8), dp(16), dp(8))
            addView(iconButton(R.drawable.ic_set_back, getString(R.string.back), ::leave))
            addView(textView(resources.getQuantityString(R.plurals.stickers_new, pictures.size, pictures.size), 22f) {
                setPadding(dp(6), 0, dp(6), 0)
                layoutParams = stretched()
            })
            addView(addButton)
        }
    }

    private fun createPreview() = StickerPreview(activity, draft, onPick = { tabs.pick(it) }, onSettled = { tabs.refresh() }).apply {
        // Over the video, which only it is there to show.
        paintPage()
        contentDescription = activity.getString(R.string.sticker_preview)
    }

    private fun createShown() = FrameLayout(activity).apply {
        layoutParams = fullWidth(activity.dp(PREVIEW_DP))
        frames?.let { addView(it, FrameLayout.LayoutParams(1, 1)) }
        preview.player = frames?.player
        addView(preview, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun createChoices() = with(activity) {
        column {
            setPadding(dp(16), dp(4), dp(16), dp(16))
            addView(collages.view.detached())
            strip?.let {
                addView(rowSubtitle(getString(R.string.stickers_together), bottomDp = 8))
                addView(it)
            }
            addView(tabs.view)
            source.edited?.let { addView(keepSwitch(it)) }
            addView(titledSection(R.string.sticker_folder, R.string.sticker_folder_desc, topDp = 12))
            addView(lasting.folders.view.detached())
            addView(titledSection(R.string.sticker_words, R.string.sticker_words_desc, topDp = 14))
            addView(lasting.words.detached())
        }
    }

    private fun fill(strip: StickerStrip) = Thread {
        for (picture in pictures) {
            if (isClosed) return@Thread
            val (thumbnail, moves) = Stickers.thumbnail(activity, picture) ?: continue
            activity.runOnUiThread { strip.add(thumbnail, moves) }
        }
    }.start()

    private fun keepSwitch(original: String): View = with(activity) {
        val words = lasting.words
        val keep = materialSwitch(replaced == null) { on ->
            replaced = if (on) null else original
            if (!on && words.text.isBlank()) words.setText(StickerWords.of(this, original).joinToString(", "))
        }
        toggleRow(R.string.sticker_keep_original, R.string.sticker_keep_original_desc, keep).apply { setPadding(0, dp(12), 0, 0) }
    }

    /** In sight while the words are written; on a phone on its side it would leave no room for them above the keyboard. */
    fun placeTop() {
        val holder = if (activity.resources.configuration.screenHeightDp >= 700) view else scrolled
        for ((i, part) in listOf(header, shown).withIndex()) {
            holder.addView(part.detached(), i)
        }
    }

    /** As [draft] has it at each moment. */
    private fun shown(collage: Collage) = MovingPicture.of(collage.width, collage.height, collage.durationMs) { canvas, ms ->
        draft.collage?.run { draw(canvas, ms, alone = if (inTurn) draft.cell else -1) }
    }

    private fun showDraft() {
        val collage = draft.collage
        if (collage != null && preview.moving?.run { width == collage.width && height == collage.height && durationMs == collage.durationMs } == false) {
            preview.moving = shown(collage)
        }
        preview.invalidate()
        strip?.follow()
        val height = activity.dp(if (draft.takesFinger) DRAWING_DP else PREVIEW_DP)
        if (shown.layoutParams.height != height) shown.layoutParams = shown.layoutParams.apply { this.height = height }
        video?.follow()
        added.follow()
    }

    private fun addAll() {
        addButton.isEnabled = false
        // Another page would take the place of the one being made.
        collages.hide()
        isAdding = true
        video?.release()
        // It may go on, if the collage can not be kept.
        added.pause()
        val collage = draft.collage ?: return add(pictures)
        activity.inBackground({ collage.keep(activity) }) { made ->
            if (made != null) return@inBackground add(listOf(made))
            isAdding = false
            addButton.isEnabled = true
            collages.show()
            activity.tellNotRead()
        }
    }

    private fun add(pictures: List<Uri>) = activity.addStickersAndFinish(
        pictures, lasting.folders.picked, draft.finished(), StickerWords.parse(lasting.words.text.toString()), tellIfDone = activity.intent.action != null || lasting.sound != null,
        clip = if (pictures.size > 1) draft.pace() else draft.clip.takeIf { draft.motion != null }, replaced = replaced, edited = source.edited, draft = lasting.draftId,
        // Many keep each its own, whatever the one on show has.
        sound = draft.added, isSilent = !isOfMany && !draft.clip.withSound, tune = if (isOfMany) SoundTune() else draft.clip.tune
    ) { done -> addButton.text = activity.getString(R.string.percent, (done * 100).toInt()) }

    private companion object {
        const val PREVIEW_DP = 230
        const val DRAWING_DP = 320
    }
}
