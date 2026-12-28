package com.iannox.kibo

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File

/** Crops a picture of the clipboard, covers parts of it and writes on it. What is made is another clip: the one it was made of stays. */
class RetouchActivity : Activity() {
    private lateinit var view: RetouchView
    private var isWide = false
    private lateinit var undo: View
    private lateinit var save: TextView
    private lateinit var tools: LinearLayout
    private lateinit var looks: LinearLayout

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        val file = File(KiboClipboardProvider.getImagesDir(this), intent.getStringExtra(EXTRA_PICTURE).orEmpty())
        Thread {
            val picture = try {
                BitmapFactory.decodeFile(file.path)
            } catch (_: OutOfMemoryError) {
                null
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (picture == null) return@runOnUiThread giveUp()
                view = RetouchView(this, picture, ::askWords, ::showChanges).apply { contentDescription = getString(R.string.image) }
                showContent()
            }
        }.start()
    }

    // The manifest keeps the screen, and what was done on it, as the phone turns or its theme changes.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::view.isInitialized) showContent()
    }

    private fun showContent() {
        (view.parent as? ViewGroup)?.removeView(view)
        isWide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        setContentView(createContent())
        showTools()
        showChanges()
    }

    private fun giveUp() {
        Toast.makeText(this, getString(R.string.photo_not_read), Toast.LENGTH_LONG).show()
        finish()
    }

    /** The picture has the whole height of a [isWide] screen, with the rest beside it. */
    private fun createContent(): View {
        val header = createHeader()
        tools = if (isWide) column() else row()
        tools.setPadding(dp(12), dp(4), dp(12), dp(4))
        looks = column {
            setPadding(dp(16), dp(4), dp(16), dp(10))
            // As tall with every tool, or the picture would jump.
            minimumHeight = dp(LOOKS_DP)
        }
        return (if (isWide) row() else column()).apply {
            setBackgroundColor(uiColor(R.color.kb_background))
            padForSystemBarsAndKeyboard()
            if (isWide) {
                addView(view, stretched(MATCH))
                addView(ScrollView(context).apply {
                    addView(column {
                        addView(header)
                        addView(tools)
                        addView(looks)
                    })
                }, LinearLayout.LayoutParams(dp(SIDE_DP), MATCH))
            } else {
                addView(header)
                addView(view, LinearLayout.LayoutParams(MATCH, 0, 1f))
                addView(HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(tools)
                })
                addView(looks)
            }
        }
    }

    private fun createHeader() = row {
        setPadding(dp(8), dp(8), dp(16), dp(4))
        addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { finish() })
        addView(textView(getString(R.string.retouch), 22f) {
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = stretched()
        })
        undo = iconButton(R.drawable.ic_tb_undo, getString(R.string.drawing_undo)) { view.undo() }
        addView(undo)
        save = accentPill(getString(R.string.retouch_save), ::keep)
        addView(save, wrapped().apply { marginStart = dp(8) })
    }

    private fun showChanges() {
        undo.isEnabled = view.canUndo
        undo.alpha = if (view.canUndo) 1f else 0.35f
        save.isEnabled = view.canUndo
        save.alpha = undo.alpha
    }

    private fun showTools() {
        tools.removeAllViews()
        val buttons = Retouch.Tool.entries.map { tool ->
            choiceButton(getString(tool.label), tool == view.tool) {
                view.tool = tool
                showTools()
            }
        }
        if (isWide) evenRows(buttons).forEach(tools::addView)
        else for (button in buttons) {
            button.setPadding(dp(16), 0, dp(16), 0)
            tools.addView(button, wrapped(dp(40)).apply { marginEnd = dp(6) })
        }
        showLooks()
    }

    private fun showLooks() {
        looks.removeAllViews()
        val hint = when (view.tool) {
            Retouch.Tool.CROP -> R.string.retouch_crop_desc
            Retouch.Tool.COVER -> R.string.retouch_cover_desc
            Retouch.Tool.WORDS -> R.string.retouch_words_desc
            else -> R.string.retouch_zoom_desc
        }
        looks.addView(rowSubtitle(getString(hint), bottomDp = 8))
        if (view.tool == Retouch.Tool.CROP) return
        val isCover = view.tool == Retouch.Tool.COVER
        looks.addView(colorSwatches(R.string.ink_color, if (isCover) KiboPrefs.RETOUCH_COVER else KiboPrefs.RETOUCH_COLOR, SWATCHES))
        if (isCover) return
        val sizes = listOf(R.string.retouch_small, R.string.retouch_medium, R.string.retouch_large).mapIndexed { i, name -> i to getString(name) }
        looks.addView(choiceButtons(sizes, KiboPrefs.RETOUCH_SIZE.get(this), radiusDp = 20) {
            KiboPrefs.RETOUCH_SIZE.set(this, it)
        }, fullWidth().apply { topMargin = dp(8) })
    }

    private fun askWords(words: Retouch.Words) {
        val field = writingField(R.string.sticker_text_hint, words.text, R.color.key_action_bg).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = 4
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.retouch_words))
            .setView(FrameLayout(this).apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(field)
            })
            .setPositiveButton(getString(R.string.set)) { _, _ -> view.write(words, words.copy(text = field.text.toString().trim())) }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
            .window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        field.requestFocus()
    }

    private fun keep() {
        save.isEnabled = false
        val picture = view.picture
        val retouch = view.retouch
        Thread {
            val isKept = try {
                val png = ByteArrayOutputStream().also { retouch.toBitmap(picture).compress(Bitmap.CompressFormat.PNG, 100, it) }
                ClipboardHistory.addPicture(this, png.toByteArray())
            } catch (_: OutOfMemoryError) {
                false
            }
            runOnUiThread {
                if (!isKept) return@runOnUiThread giveUp()
                ComingBack.to(Panel.CLIPBOARD)
                finish()
            }
        }.start()
    }

    companion object {
        /** The name of its file, among those of the clipboard. */
        const val EXTRA_PICTURE = "picture"
        private const val LOOKS_DP = 142
        private const val SIDE_DP = 340
        private val SWATCHES = intArrayOf(
            0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF5252.toInt(), 0xFFFFEB3B.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt()
        )
    }
}
