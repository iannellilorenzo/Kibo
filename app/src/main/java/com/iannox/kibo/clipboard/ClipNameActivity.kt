package com.iannox.kibo.clipboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import com.iannox.kibo.R
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.startWriting

/** Asks what to call a pinned clip, over the app being written in: in the clipboard panel there are no keys to write it with. */
class ClipNameActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(EXTRA_CLIP, -1)
        val clip = ClipboardHistory.entries(this).find { it.id == id } ?: return finish()
        val name = writingField(R.string.clip_name_hint, clip.name.orEmpty(), R.color.key_action_bg).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(InputFilter.LengthFilter(ClipboardHistory.MAX_NAME))
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.clip_name_title))
            .setView(FrameLayout(this).apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(name)
            })
            .setPositiveButton(getString(R.string.set)) { _, _ -> ClipboardHistory.rename(this, id, name.text.toString()) }
            .setNegativeButton(getString(R.string.cancel), null)
            .setOnDismissListener { finish() }
            .showStyled()
            .startWriting(name)
    }

    companion object {
        /** The id of the clip. */
        private const val EXTRA_CLIP = "clip"

        fun open(context: Context, clip: Long) = context.startActivity(
            Intent(context, ClipNameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(EXTRA_CLIP, clip)
        )
    }
}
