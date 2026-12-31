package com.iannox.kibo.stickers.editor

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.stickers.SoundPicker
import com.iannox.kibo.stickers.StickerDrafts
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerPickerActivity
import com.iannox.kibo.stickers.StickerSounds
import com.iannox.kibo.stickers.wordsField
import com.iannox.kibo.ui.MakingActivity
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.inBackground
import java.io.File

/** Makes stickers of the pictures or videos it is opened with, by [StickerPickerActivity] or by another app, on a [MakerPage]. */
class StickerMakerActivity : MakingActivity() {
    /** Null only if there is nothing to make a sticker of. */
    private var page: MakerPage? = null
    private lateinit var lasting: MakerPage.Lasting
    private var onScreen = false

    override val isUnsaved get() = page?.isUnsaved == true

    /** Of what is kept if it is left halfway. */
    private lateinit var draftId: String
    private var isLeaving = false

    private val work = LongWork(this, onEnd = { page?.play() })
    private val parts = VideoPart(this, onOpen = { page?.pause() }, onClose = { page?.play() })
    private val layers = LayerPicker(
        this, work, parts, lastsMs = { page?.draft?.ownLastsMs }, onLayer = { page?.tabs?.add(it) }, onTextPhoto = { page?.tabs?.fillText(it) }
    )

    private val sounds = SoundPicker(this, onOpen = { page?.pause() }, onGivenUp = { page?.play() }) {
        page?.add(it)
        page?.play()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        val source = MakerSource.of(this, intent)
        if (source == null) {
            Toast.makeText(this, getString(R.string.sticker_no_picture), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        draftId = intent.getStringExtra(MakerSource.EXTRA_DRAFT) ?: StickerDrafts.newId()
        lasting = MakerPage.Lasting(
            source,
            draftId,
            CollageMaker(this, separate = source.pictures, work, parts, draft = { page?.draft }, ::startWith),
            layers,
            sounds,
            FolderChoice(this, source.draft?.folder ?: intent.getIntExtra(StickerPickerActivity.EXTRA_FOLDER, StickerFolders.NONE)),
            words = wordsField(R.string.sticker_words_hint, source.draft?.words.orEmpty(), fill = R.color.key_bg),
            sound = intent.getStringExtra(EXTRA_SOUND)?.let { StickerSounds.cut(this, it) }?.takeIf(File::exists)
        )
        startWith(source.pictures)
    }

    private fun startWith(pictures: List<Uri>) {
        page?.close()
        val next = MakerPage(this, pictures, lasting, ::canPlay)
        page = next
        setContentView(next.view)
        next.open()
    }

    /** It would sound with nothing on show, or take a decoder from what is being asked about or made. */
    private fun canPlay() = onScreen && !parts.isAsking && !sounds.isAsking && !work.isUnderWay

    // The manifest keeps the screen from being made anew as the phone turns.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        page?.placeTop()
    }

    override fun onPause() {
        super.onPause()
        onScreen = false
        page?.pause()
        parts.pause()
        sounds.pause()
    }

    override fun onResume() {
        super.onResume()
        onScreen = true
        parts.resume()
        page?.play()
    }

    override fun leaveUnsaved() {
        if (isLeaving) return
        val keep = page?.keeper() ?: return super.leaveUnsaved()
        isLeaving = true
        inBackground(keep) { kept ->
            isLeaving = false
            if (kept == null) return@inBackground super.leaveUnsaved()
            Toast.makeText(this, getString(R.string.sticker_draft_kept), Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    // It is not among the recent apps: left for another one, nothing leads back here.
    override fun onStop() {
        super.onStop()
        if (!isFinishing && isUnsaved && !isLeaving) page?.keeper()?.let { inBackground(it) {} }
    }

    override fun onDestroy() {
        page?.close()
        parts.release()
        sounds.close()
        work.giveUp()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (sounds.onResult(requestCode, resultCode, data)) return
        val picked = data?.data ?: return
        if (resultCode == RESULT_OK) layers.onPicked(requestCode, picked)
    }

    companion object {
        /** The name of one of the sounds cut by [StickerSounds], for the new sticker. */
        const val EXTRA_SOUND = "sound"
    }
}
