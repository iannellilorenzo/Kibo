package com.iannox.kibo.clipboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.HeldValue
import com.iannox.kibo.ui.MaterialSwitch
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.startWriting
import com.iannox.kibo.ui.toggleRow

/** Asks what a [ClipFolder] is like, over the app being written in: in the clipboard panel there are no keys to name it with. */
class ClipFolderActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editClipFolder(ClipFolders.find(this, intent.getIntExtra(EXTRA_FOLDER, ClipFolders.NONE)), onClose = ::finish) { folder ->
            val clip = intent.getLongExtra(EXTRA_CLIP, -1)
            if (clip != -1L) ClipboardHistory.move(this, clip, folder.id)
            intent.getStringExtra(EXTRA_TEXT)?.let { ClipboardHistory.keep(this, it, folder.id) }
        }
    }

    companion object {
        /** The id of one, or none for a new one. */
        private const val EXTRA_FOLDER = "folder"
        /** The id of a clip to put in it. */
        private const val EXTRA_CLIP = "clip"
        /** A text to put in it, a clip already or not. */
        private const val EXTRA_TEXT = "text"

        fun open(context: Context, folder: Int = ClipFolders.NONE, clip: Long? = null, text: String? = null) = context.startActivity(
            Intent(context, ClipFolderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(EXTRA_FOLDER, folder)
                .putExtra(EXTRA_TEXT, text)
                .apply { if (clip != null) putExtra(EXTRA_CLIP, clip) }
        )
    }
}

private val FOLDER_COLORS = intArrayOf(
    0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), 0xFFFF9800.toInt(), 0xFFE91E63.toInt(), 0xFF9C27B0.toInt(), 0xFF00BCD4.toInt()
)

/** Lets the user change [folder], or make a new one of a null one. */
internal fun Activity.editClipFolder(folder: ClipFolder?, onClose: () -> Unit = {}, onSaved: (ClipFolder) -> Unit = {}) {
    var color = folder?.color ?: FOLDER_COLORS[ClipFolders.all(this).size % FOLDER_COLORS.size]
    val name = writingField(R.string.clip_folder_name, folder?.name.orEmpty(), R.color.key_action_bg).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        filters = arrayOf(InputFilter.LengthFilter(ClipFolders.MAX_NAME))
    }
    lateinit var forever: MaterialSwitch
    forever = materialSwitch(folder?.keepsForever == true) { on -> if (on) confirmForever(R.string.clip_folder_forever_message, onRefused = { forever.isChecked = false }) }
    val dialog = AlertDialog.Builder(this)
        .setTitle(getString(if (folder == null) R.string.clip_folder_new else R.string.clip_folder_edit))
        .setView(ScrollView(this).apply {
            addView(column {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(name)
                addView(colorSwatches(
                    R.string.clip_folder_color, HeldValue(Int.MIN_VALUE, Int.MAX_VALUE, color) { color = it }, FOLDER_COLORS
                ), fullWidth().apply { topMargin = dp(16) })
                addView(toggleRow(R.string.clip_folder_forever, R.string.clip_folder_forever_desc, forever), fullWidth().apply { topMargin = dp(12) })
            })
        })
        .setPositiveButton(getString(R.string.set)) { _, _ ->
            val called = name.text.toString().ifBlank { getString(R.string.clip_folder) }
            onSaved(ClipFolders.save(this, ClipFolder(folder?.id ?: ClipFolders.NONE, called, color, forever.isChecked)))
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .apply { if (folder != null) setNeutralButton(getString(R.string.clip_folder_delete), null) }
        .setOnDismissListener { onClose() }
        .showStyled()
    dialog.startWriting(name)
    // Set here, or a tap would close this one before the answer.
    if (folder != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.clip_folder_delete_title, folder.name))
            .setMessage(getString(R.string.clip_folder_delete_message))
            .setPositiveButton(getString(R.string.clip_folder_delete)) { _, _ ->
                ClipFolders.delete(this, folder.id)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }
}

/** What no timer takes away stays readable to whoever has the phone in hand: that has to be wanted. */
internal fun Activity.confirmForever(message: Int, onRefused: () -> Unit, onAccepted: () -> Unit = {}) {
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.clip_folder_forever_title))
        .setMessage(getString(message))
        .setPositiveButton(getString(R.string.clip_folder_forever)) { _, _ -> onAccepted() }
        .setNegativeButton(getString(R.string.cancel)) { _, _ -> onRefused() }
        .setOnCancelListener { onRefused() }
        .showStyled()
}
