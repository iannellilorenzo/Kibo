package com.iannox.kibo.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.pictures.giveUpPicture
import com.iannox.kibo.pictures.pictureHeader
import com.iannox.kibo.pictures.pictureScreen
import com.iannox.kibo.pictures.savePill
import com.iannox.kibo.prefs.IntValue
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.detached
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.pickMedia
import com.iannox.kibo.ui.plainPill
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showNotice

/** Has the user pick a picture and move it about until it makes a good [OwnIcon], or change the [one][EXTRA_ICON] they made. */
class OwnIconActivity : Activity() {
    private lateinit var view: IconCropView
    private lateinit var save: TextView

    private val icon by lazy { intent.getLongExtra(EXTRA_ICON, 0L).takeIf { it > 0 } }

    /** Whether the picture is not kept with the icon yet. */
    private var isNewPicture = false

    /** Whether a picture was asked for and has not come yet. */
    private var isPicking = false

    /** The color of the picture's edges, which goes on past them unseen. */
    private var edges = Color.WHITE

    private val backColor = object : IntValue {
        override val min = Int.MIN_VALUE
        override val max = Int.MAX_VALUE
        override val default get() = edges
        override fun get(context: Context) = view.back
        override fun set(context: Context, value: Int) {
            view.back = value
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        // Android may have closed Kibo meanwhile: the one being picked is on its way, one being moved about is lost.
        isPicking = savedInstanceState?.getBoolean(STATE_PICKING) == true
        if (isPicking) return
        val icon = icon ?: return pickPicture()
        inBackground({ OwnIcon.design(this, icon)?.let { it to colorOfEdges(it.picture) } }) { found ->
            val (design, color) = found ?: return@inBackground giveUpPicture()
            edges = color
            // Without what it was made of, the finished icon takes its place.
            isNewPicture = design.back == null
            show(design)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PICKING, isPicking)
    }

    // The manifest keeps the screen, and what was done on it, as the phone turns or its theme changes.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::view.isInitialized) showContent()
    }

    private fun pickPicture() {
        isPicking = true
        pickMedia("image/*", REQ_PICTURE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        isPicking = false
        val uri = data?.data
        if (uri == null) {
            if (!::view.isInitialized) finish()
            return
        }
        inBackground({ read(uri).let { it to colorOfEdges(it) } }) { found ->
            if (found == null) {
                if (::view.isInitialized) showNotice(getString(R.string.photo_not_read), NoticeTone.ERROR) else giveUpPicture()
                return@inBackground
            }
            val (picture, color) = found
            edges = color
            isNewPicture = true
            show(OwnIcon.Design(picture, IconCrop(picture.width, picture.height), color))
        }
    }

    private fun show(design: OwnIcon.Design) {
        view = IconCropView(this, design.picture, design.crop, design.back ?: edges).apply {
            contentDescription = getString(R.string.own_icon_picture)
        }
        showContent()
    }

    private fun showContent() {
        view.detached()
        save = savePill(::keep)
        setContentView(pictureScreen(pictureHeader(R.string.own_icon, save), view, column {
            setPadding(dp(16), dp(12), dp(16), dp(16))
            addView(rowSubtitle(getString(R.string.own_icon_how), bottomDp = 10))
            addView(row {
                addView(plainPill(getString(R.string.own_icon_fill)) { view.crop = view.crop.filling() })
                addView(plainPill(getString(R.string.own_icon_whole)) { view.crop = view.crop.whole() }.margins { marginStart = dp(8) })
                addView(plainPill(getString(R.string.own_icon_other), ::pickPicture).margins { marginStart = dp(8) })
            })
            addView(rowSubtitle(getString(R.string.own_icon_back), bottomDp = 8).apply { setPadding(0, dp(14), 0, paddingBottom) })
            addView(colorSwatches(R.string.own_icon_back, backColor, intArrayOf(edges, *BACKS).distinct().toIntArray()))
        }))
    }

    private fun keep() {
        save.isEnabled = false
        val picture = view.picture
        val crop = view.crop
        val back = view.back
        inBackground({ OwnIcon.save(this, picture, crop, back, icon, isNewPicture) }) { saved ->
            if (saved == null) {
                save.isEnabled = true
                return@inBackground showNotice(getString(R.string.file_not_written), NoticeTone.ERROR)
            }
            setResult(RESULT_OK)
            // Android lets only a screen in front ask for it.
            if (icon == null && !OwnIcon.isOnHome(this)) OwnIcon.putOnHome(this)
            finish()
        }
    }

    private fun read(uri: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
        // Its pixels are read, which one kept by the graphics card does not allow.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val size = info.size
        val scale = MAX_SIDE_PX / maxOf(size.width, size.height).toFloat()
        if (scale < 1) {
            decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
        }
    }

    /** White for those one can see through. */
    private fun colorOfEdges(picture: Bitmap): Int {
        val right = picture.width - 1
        val bottom = picture.height - 1
        val seen = (0..EDGE_STEPS).flatMap { i ->
            val x = right * i / EDGE_STEPS
            val y = bottom * i / EDGE_STEPS
            listOf(picture.getPixel(x, 0), picture.getPixel(x, bottom), picture.getPixel(0, y), picture.getPixel(right, y))
        }.filter { Color.alpha(it) == 0xFF }
        if (seen.size < EDGE_STEPS) return Color.WHITE
        fun average(part: (Int) -> Int) = seen.sumOf(part) / seen.size
        return Color.rgb(average(Color::red), average(Color::green), average(Color::blue))
    }

    companion object {
        /** The number of the icon to change. */
        const val EXTRA_ICON = "icon"
        private const val REQ_PICTURE = 1
        private const val STATE_PICKING = "picking"
        // It is kept with the icon, and goes in the backups.
        private const val MAX_SIDE_PX = 1440
        private const val EDGE_STEPS = 32
        private val BACKS = intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFE3E3EF.toInt(), 0xFF4E5B91.toInt(), 0xFF649E6C.toInt())
    }
}
