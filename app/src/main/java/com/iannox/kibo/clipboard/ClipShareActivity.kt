package com.iannox.kibo.clipboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ScrollView
import android.widget.Toast
import com.iannox.kibo.R
import com.iannox.kibo.bar.BarPieces
import com.iannox.kibo.prefs.offerToOtherApps
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.choiceButton
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled

/** Pins a text or a link shared from another app, over that app: in which folder and called what, the user says. */
class ClipShareActivity : Activity() {
    private var folder = ClipFolders.NONE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (!ClipboardHistory.canKeep(text)) {
            Toast.makeText(this, getString(R.string.clip_share_refused), Toast.LENGTH_LONG).show()
            return finish()
        }
        // Shared again, it is there to be put elsewhere.
        val before = ClipboardHistory.textClip(this, text)
        folder = before?.folder ?: ClipFolders.NONE
        val name = writingField(R.string.clip_share_name, before?.name.orEmpty(), R.color.key_action_bg).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(InputFilter.LengthFilter(ClipboardHistory.MAX_NAME))
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.clip_share_title))
            .setView(ScrollView(this).apply {
                addView(column {
                    setPadding(dp(20), dp(4), dp(20), 0)
                    addView(rowSubtitle(text, bottomDp = 12).apply {
                        maxLines = 3
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(name, fullWidth())
                    addView(createFolders(), fullWidth().apply { topMargin = dp(12) })
                })
            })
            .setPositiveButton(getString(R.string.pin)) { _, _ -> pin(text, name.text.toString()) }
            .setNegativeButton(getString(R.string.cancel), null)
            .setOnDismissListener { finish() }
            .showStyled()
    }

    private fun createFolders(): View {
        val rows = column()
        fun fill() {
            rows.removeAllViews()
            fun choice(label: String, id: Int) = choiceButton(label, picked = id == folder) {
                folder = id
                fill()
            }
            val choices = listOf(choice(getString(R.string.clips_pinned), ClipFolders.NONE)) +
                ClipFolders.all(this).map { choice(it.name, it.id) } +
                choiceButton(getString(R.string.clip_folder_new), picked = false) {
                    editClipFolder(null) {
                        folder = it.id
                        fill()
                    }
                }
            evenRows(choices).forEach(rows::addView)
        }
        fill()
        return rows
    }

    private fun pin(text: String, name: String) {
        ClipboardHistory.keep(this, text, folder)
        ClipboardHistory.textClip(this, text)?.let { ClipboardHistory.rename(this, it.id, name) }
        val shown = ClipboardHistory.cleanName(name) ?: BarPieces.startOf(text)
        val into = ClipFolders.find(this, folder)
        val message = if (into == null) getString(R.string.clip_pinned_from_bar, shown) else getString(R.string.clip_put_in_folder, into.name, shown)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Whether other apps can share a text to Kibo. */
        // Its type is written out: the setting it reads calls it back, and neither could be inferred.
        fun sync(context: Context): Unit = context.offerToOtherApps(ClipboardSettings.CLIP_SHARE.get(context), "ShareClips")
    }
}
