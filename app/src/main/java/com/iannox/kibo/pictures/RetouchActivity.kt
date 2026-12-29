package com.iannox.kibo.pictures

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.ClipboardHistory
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.MakingActivity
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.detached
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.startWriting
import com.iannox.kibo.ui.wrapped
import java.io.File

/** Crops a picture of the clipboard, covers parts of it and writes on it. What is made is another clip: the one it was made of stays. */
class RetouchActivity : MakingActivity() {
    private lateinit var file: File
    private lateinit var view: RetouchView
    private lateinit var undo: View
    private lateinit var save: TextView
    private lateinit var tools: LinearLayout
    private lateinit var looks: LinearLayout

    override val isUnsaved get() = ::save.isInitialized && save.isEnabled

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        file = File(KiboClipboardProvider.getImagesDir(this), intent.getStringExtra(EXTRA_PICTURE).orEmpty())
        inBackground({
            BitmapFactory.decodeFile(file.path)?.let { picture ->
                picture to RetouchDrafts.read(this, file.name)?.takeIf { it.width == picture.width && it.height == picture.height }
            }
        }) { found ->
            val (picture, draft) = found ?: return@inBackground giveUpPicture()
            view = RetouchView(this, picture, draft, ::askWords, ::showChanges).apply { contentDescription = getString(R.string.image) }
            showContent()
        }
    }

    // The manifest keeps the screen, and what was done on it, as the phone turns or its theme changes.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::view.isInitialized) showContent()
    }

    private fun showContent() {
        view.detached()
        setContentView(createContent())
        showTools()
        showChanges()
    }

    private fun createContent(): View {
        tools = if (isWide) column() else row()
        tools.setPadding(dp(12), dp(4), dp(12), dp(4))
        looks = column {
            setPadding(dp(16), dp(4), dp(16), dp(10))
            // As tall with every tool, or the picture would jump.
            minimumHeight = dp(LOOKS_DP)
        }
        undo = iconButton(R.drawable.ic_tb_undo, getString(R.string.drawing_undo)) { view.undo() }
        save = savePill(::keep)
        return pictureScreen(pictureHeader(R.string.retouch, undo, save, onBack = ::leave), view, column {
            addView(if (isWide) tools else HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(tools)
            })
            addView(looks)
        })
    }

    private fun showChanges() {
        undo.isEnabled = view.canUndo
        undo.alpha = if (view.canUndo) 1f else 0.35f
        save.isEnabled = view.canUndo
        save.alpha = undo.alpha
        // From the first change on, or the picture could run out of time under the user's fingers.
        if (view.canUndo != RetouchDrafts.has(this, file.name)) {
            if (view.canUndo) keepDraft() else ClipboardHistory.endRetouch(this, file.name)
        }
    }

    /** False if the user wants none, or the picture is gone. */
    private fun keepDraft() = RetouchSettings.RETOUCH_DRAFTS.get(this) != RetouchSettings.DRAFTS_NEVER && file.exists() &&
        RetouchDrafts.keep(this, file.name, view.retouch)

    override fun leaveUnsaved() {
        if (!keepDraft()) return super.leaveUnsaved()
        Toast.makeText(this, getString(R.string.retouch_draft_kept), Toast.LENGTH_SHORT).show()
        finish()
    }

    // It is not among the recent apps: left for another one, nothing leads back here.
    override fun onStop() {
        super.onStop()
        if (!isFinishing && isUnsaved) keepDraft()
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
        looks.addView(colorSwatches(R.string.ink_color, if (isCover) RetouchSettings.RETOUCH_COVER else RetouchSettings.RETOUCH_COLOR, SWATCHES))
        if (isCover) return
        val sizes = listOf(R.string.retouch_small, R.string.retouch_medium, R.string.retouch_large).mapIndexed { i, name -> i to getString(name) }
        looks.addView(choiceButtons(sizes, RetouchSettings.RETOUCH_SIZE.get(this), radiusDp = 20) {
            RetouchSettings.RETOUCH_SIZE.set(this, it)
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
            .startWriting(field)
    }

    private fun keep() {
        save.isEnabled = false
        val picture = view.picture
        val retouch = view.retouch
        keepPicture(onKept = { ClipboardHistory.endRetouch(this, file.name) }) { retouch.toBitmap(picture) }
    }

    companion object {
        /** The name of its file, among those of the clipboard. */
        const val EXTRA_PICTURE = "picture"
        private const val LOOKS_DP = 142
        private val SWATCHES = intArrayOf(
            0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF5252.toInt(), 0xFFFFEB3B.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt()
        )
    }
}
