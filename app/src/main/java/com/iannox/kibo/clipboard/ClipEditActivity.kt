package com.iannox.kibo.clipboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.panels.ComingBack
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.showStyled

/** Lets the user change a clip before it is pasted, or for good if it is pinned, over the app being written in: with a field of its own, all of the keyboard works on it. */
class ClipEditActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clip = ClipboardHistory.entries(this).find { it.id == intent.getLongExtra(EXTRA_CLIP, -1) && !it.isImage } ?: return finish()
        val field = writingField(R.string.clip_edit, ClipboardSettings.cleanLinks(this, clip.text), R.color.key_action_bg).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = MAX_LINES
        }

        fun keep() {
            val text = field.text.toString()
            if (text != clip.text) ClipboardHistory.recordText(this, text)
        }
        val corrects = clip.pinned && ClipboardSettings.CLIP_EDIT_PINNED.get(this)
        AlertDialog.Builder(this)
            .setTitle(getString(if (corrects) R.string.clip_edit else R.string.clip_edit_title))
            .setView(FrameLayout(this).apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(field)
            })
            .setPositiveButton(getString(R.string.tool_paste)) { _, _ ->
                if (ClipboardSettings.CLIP_EDIT_KEEP.get(this)) keep()
                ComingBack.with(field.text.toString(), intent.getStringExtra(EXTRA_APP))
            }
            .setNeutralButton(getString(if (corrects) R.string.clip_edit_correct else R.string.clip_edit_save)) { _, _ ->
                if (!corrects) keep()
                else if (!ClipboardHistory.correct(this, clip.id, field.text.toString())) {
                    Toast.makeText(this, getString(R.string.clip_share_refused), Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .setOnDismissListener { finish() }
            .showStyled()
        // Asked as the window opens, it would come before the keyboard has closed on the app behind.
        field.requestFocus()
        field.postDelayed({ getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }, OPENS_AFTER_MS)
    }

    companion object {
        /** The id of the clip. */
        const val EXTRA_CLIP = "clip"
        /** The package of the app to paste it in. */
        const val EXTRA_APP = "app"
        private const val MAX_LINES = 8
        private const val OPENS_AFTER_MS = 200L
    }
}
