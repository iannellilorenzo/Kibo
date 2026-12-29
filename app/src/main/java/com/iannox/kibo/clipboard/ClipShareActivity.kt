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
import android.widget.ImageView
import android.widget.LinearLayout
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
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled

/** Pins a text, a link or a picture shared from another app, over that app: in which folder and called what, the user says. */
class ClipShareActivity : Activity() {
    private var folder = ClipFolders.NONE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val picture = intent.clipData?.takeIf { intent.type?.startsWith("image/") == true && it.itemCount > 0 }?.getItemAt(0)?.uri
        if (picture == null) return askAbout(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty())
        // Read at once: the right to do so ends with this screen.
        inBackground({ ClipboardHistory.readShared(this, picture) }) { shared ->
            if (shared == null) refuse(R.string.clip_share_picture_refused) else askAbout(shared)
        }
    }

    private fun refuse(why: Int) {
        Toast.makeText(this, getString(why), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun askAbout(text: String) {
        if (!ClipboardHistory.canKeep(text)) return refuse(R.string.clip_share_refused)
        val shown = rowSubtitle(text, bottomDp = 12).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        ask(ClipboardHistory.textClip(this, text), shown, fullWidth()) { name ->
            ClipboardHistory.keep(this, text, folder)
            ClipboardHistory.textClip(this, text)?.let { ClipboardHistory.rename(this, it.id, name) }
            tellPinned(ClipboardHistory.cleanName(name) ?: BarPieces.startOf(text))
        }
    }

    private fun askAbout(picture: ClipboardHistory.SharedPicture) {
        val shown = ImageView(this).apply {
            setImageBitmap(picture.preview)
            contentDescription = getString(R.string.image)
        }
        ask(ClipboardHistory.pictureClip(this, picture), shown, fullWidth(dp(160)).apply { bottomMargin = dp(12) }) { name ->
            inBackground({ ClipboardHistory.keep(this, picture, folder, name) }, evenIfGone = true) { kept ->
                if (kept == true) tellPinned(ClipboardHistory.cleanName(name) ?: getString(R.string.image)) else refuse(R.string.clip_share_picture_refused)
            }
        }
    }

    /** Asks where to pin what is [shown]. Shared again, it is there [before], to be put elsewhere. */
    private fun ask(before: ClipboardHistory.Entry?, shown: View, place: LinearLayout.LayoutParams, onPin: (name: String) -> Unit) {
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
                    addView(shown, place)
                    addView(name, fullWidth())
                    addView(createFolders(), fullWidth().apply { topMargin = dp(12) })
                })
            })
            .setPositiveButton(getString(R.string.pin)) { _, _ -> onPin(name.text.toString()) }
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

    private fun tellPinned(shown: String) {
        val into = ClipFolders.find(this, folder)
        val message = if (into == null) getString(R.string.clip_pinned_from_bar, shown) else getString(R.string.clip_put_in_folder, into.name, shown)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Whether other apps can share to Kibo what it pins. */
        // Its type is written out: the setting it reads calls it back, and neither could be inferred.
        fun sync(context: Context): Unit = context.offerToOtherApps(ClipboardSettings.CLIP_SHARE.get(context), "ShareClips")
    }
}
