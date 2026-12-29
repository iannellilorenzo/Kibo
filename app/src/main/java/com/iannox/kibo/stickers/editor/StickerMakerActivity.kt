package com.iannox.kibo.stickers.editor

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.stickers.StickerFolders
import com.iannox.kibo.stickers.StickerPickerActivity
import com.iannox.kibo.stickers.stickerWordsField
import com.iannox.kibo.ui.MakingActivity
import com.iannox.kibo.ui.ScreenTheme

/** Makes stickers of the pictures or videos it is opened with, by [StickerPickerActivity] or by another app, on a [MakerPage]. */
class StickerMakerActivity : MakingActivity() {
    /** Null only if there is nothing to make a sticker of. */
    private var page: MakerPage? = null
    private lateinit var lasting: MakerPage.Lasting
    private var onScreen = false

    override val isUnsaved get() = page?.isUnsaved == true

    private val work = LongWork(this, onEnd = { page?.play() })
    private val parts = VideoPart(this, onOpen = { page?.pause() }, onClose = { page?.play() })
    private val layers = LayerPicker(
        this, work, parts, lastsMs = { page?.draft?.ownLastsMs }, onLayer = { page?.tabs?.add(it) }, onTextPhoto = { page?.tabs?.fillText(it) }
    )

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
        lasting = MakerPage.Lasting(
            source,
            CollageMaker(this, separate = source.pictures, work, parts, draft = { page?.draft }, ::startWith),
            layers,
            FolderChoice(this, intent.getIntExtra(StickerPickerActivity.EXTRA_FOLDER, StickerFolders.NONE)),
            words = stickerWordsField(fill = R.color.key_bg)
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
    private fun canPlay() = onScreen && !parts.isAsking && !work.isUnderWay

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
    }

    override fun onResume() {
        super.onResume()
        onScreen = true
        parts.resume()
        page?.play()
    }

    override fun onDestroy() {
        page?.close()
        parts.release()
        work.giveUp()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val picked = data?.data ?: return
        if (resultCode == RESULT_OK) layers.onPicked(requestCode, picked)
    }
}
