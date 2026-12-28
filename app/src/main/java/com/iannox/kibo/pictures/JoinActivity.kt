package com.iannox.kibo.pictures

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.uiColor
import java.io.File

/** Joins pictures of the clipboard in one, and screenshots of a page scrolled from one to the next without what they repeat. They stay as they are. */
class JoinActivity : Activity() {
    private class Picture(val file: File, val size: PictureStrip.Size, val preview: Bitmap, val rows: ScreenSeam.Rows)

    /** [pictures] in the order they are joined in, and the seam between each and the next. */
    private class Order(val pictures: List<Picture>) {
        val seams = pictures.zipWithNext { upper, lower -> ScreenSeam.between(upper.rows, lower.rows) }
        val found = seams.count { it != null }
    }

    private lateinit var order: Order
    private lateinit var reversed: Order
    private var isDown = true
    private var isCut = true
    private lateinit var strip: PictureStrip
    private lateinit var preview: PreviewView
    private lateinit var save: TextView
    private lateinit var controls: LinearLayout

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        setContentView(column { setBackgroundColor(uiColor(R.color.kb_background)) })
        val folder = KiboClipboardProvider.getImagesDir(this)
        val files = intent.getStringArrayExtra(EXTRA_PICTURES).orEmpty().map { File(folder, it) }
        Thread {
            val pictures = files.mapNotNull(::read)
            val orders = if (pictures.size < 2) null else listOf(Order(pictures), Order(pictures.reversed()))
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (orders == null) return@runOnUiThread giveUpPicture()
                // The clips have the last screenshot first, and they may well be tapped like that.
                val (likely, other) = orders.sortedByDescending { it.found }
                order = likely
                reversed = other
                showContent()
            }
        }.start()
    }

    private fun decode(file: File): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            // One that was joined before may be too long to go in again whole.
            inSampleSize = ClipboardHistory.sampleSize(bounds.outWidth, bounds.outHeight) { w, h -> w.toLong() * h <= PictureStrip.MAX_PIXELS }
        })
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun read(file: File): Picture? {
        val picture = decode(file) ?: return null
        val width = minOf(picture.width, PREVIEW_WIDTH)
        val small = Bitmap.createScaledBitmap(picture, width, (picture.height * width / picture.width).coerceAtLeast(1), true)
        val rows = ScreenSeam.Rows(Light.of(picture))
        val size = PictureStrip.Size(picture.width, picture.height)
        if (small !== picture) picture.recycle()
        return Picture(file, size, small, rows)
    }

    // The manifest keeps the screen as the phone turns or its theme changes.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::order.isInitialized) showContent()
    }

    private fun showContent() {
        preview = PreviewView(this)
        save = savePill(::keep)
        controls = column { setPadding(dp(16), dp(8), dp(16), dp(10)) }
        setContentView(pictureScreen(
            pictureHeader(R.string.join_pictures, save),
            ScrollView(this).apply {
                setPadding(dp(16), dp(8), dp(16), dp(8))
                clipToPadding = false
                addView(preview)
            },
            controls
        ))
        showStrip()
    }

    private fun showStrip() {
        strip = PictureStrip(order.pictures.map { it.size }, isDown, if (isDown && isCut) order.seams else emptyList())
        preview.requestLayout()
        preview.invalidate()
        controls.removeAllViews()
        fun choice(vararg names: Int, picked: Int, onPick: (Int) -> Unit) = choiceButtons(
            names.mapIndexed { i, name -> i to getString(name) }, picked, radiusDp = 20
        ) {
            onPick(it)
            showStrip()
        }
        controls.addView(choice(R.string.join_down, R.string.join_across, picked = if (isDown) 0 else 1) { isDown = it == 0 })
        if (isDown && order.found > 0) controls.addView(choice(R.string.join_cut, R.string.join_whole, picked = if (isCut) 0 else 1) {
            isCut = it == 0
        }, fullWidth().apply { topMargin = dp(8) })
        controls.addView(choiceButton(getString(R.string.join_reverse), picked = false) {
            order = reversed.also { reversed = order }
            showStrip()
        }, fullWidth(dp(40)).apply { topMargin = dp(8) })
        if (isDown) controls.addView(rowSubtitle(getString(if (order.found > 0) R.string.join_cut_desc else R.string.join_no_seam)))
    }

    private fun keep() {
        save.isEnabled = false
        save.alpha = 0.35f
        val strip = strip
        val pictures = order.pictures
        keepPicture {
            val joined = Bitmap.createBitmap(strip.width, strip.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(joined)
            // One at a time: together they may not fit in memory.
            val areAllThere = pictures.withIndex().all { (i, it) ->
                val picture = decode(it.file) ?: return@all false
                strip.draw(canvas, i, picture, it.size.height)
                picture.recycle()
                true
            }
            joined.takeIf { areAllThere }
        }
    }

    private inner class PreviewView(context: Context) : View(context) {
        init {
            contentDescription = getString(R.string.image)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(width, (strip.height.toLong() * width / strip.width).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            val scale = width.toFloat() / strip.width
            for ((i, picture) in order.pictures.withIndex()) strip.draw(canvas, i, picture.preview, picture.size.height, scale)
        }
    }

    companion object {
        /** The names of their files, among those of the clipboard. */
        const val EXTRA_PICTURES = "pictures"
        const val MOST = 10
        private const val PREVIEW_WIDTH = 720
    }
}
