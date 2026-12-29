package com.iannox.kibo.clipboard

import android.content.Intent
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.EditClip
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ACTION
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_ENTER
import com.iannox.kibo.keyboard.KeySpec.Companion.STYLE_NORMAL
import com.iannox.kibo.keyboard.Start
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.pictures.RetouchActivity
import com.iannox.kibo.pictures.RetouchDrafts
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched

/** What can be done with a clip held, on its card. */
internal class ClipCardMenu(private val host: PanelHost, private val look: ClipLook, private val actions: Actions) {
    /** What an open card asks. */
    enum class Question { WHAT_TO_DO, WHICH_FOLDER, WHETHER_TO_DELETE }

    interface Actions {
        fun ask(clip: ClipboardHistory.Entry, question: Question)
        fun close()
        /** Closes the card, and shows what [change] did to the clips. */
        fun change(change: () -> Unit)
        fun askFolder(folder: Int, clip: Long?)
        fun pin(clip: Long)
        fun delete(clip: Long)
    }

    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    /** [clip] is in [folder], of the [folders] there are. */
    fun create(question: Question, clip: ClipboardHistory.Entry, folder: ClipFolder?, folders: List<ClipFolder>): View = when (question) {
        Question.WHAT_TO_DO -> createActions(clip, folder)
        Question.WHICH_FOLDER -> createFolders(clip, folder, folders)
        Question.WHETHER_TO_DELETE -> createDeletion(clip)
    }.apply {
        // A finger that lands between two buttons would paste the clip.
        isClickable = true
    }

    private fun createActions(clip: ClipboardHistory.Entry, folder: ClipFolder?) = context.column {
        for (action in ClipAction.offered(context, clip.code ?: clip.text, clip.createdAtMs)) {
            addView(createAction(action), fullWidth(dp(32)).apply { bottomMargin = dp(4) })
        }
        clip.imageFileName?.takeIf { RetouchDrafts.has(context, it) }?.let { addView(createDraft(it), fullWidth().apply { bottomMargin = dp(4) }) }
        addView(context.row {
            // Out of its folder, a clip is among the others again: too much for a button that says nothing of it.
            if (folder == null) addView(look.cardButton(context.getString(if (clip.pinned) R.string.unpin else R.string.pin), STYLE_ENTER) {
                actions.change { actions.pin(clip.id) }
            }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(look.cardButton(context.getString(R.string.del)) {
                if (ClipboardHistory.isForever(context, clip)) actions.ask(clip, Question.WHETHER_TO_DELETE) else actions.change { actions.delete(clip.id) }
            }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(look.button("✕", STYLE_ACTION, 11.5f, 8, actions::close).apply {
                contentDescription = context.getString(R.string.dismiss)
            }, square(dp(30)))
        })
        addView(context.row {
            createEdit(clip)?.let { addView(it, stretched(dp(30)).apply { marginEnd = dp(4) }) }
            addView(look.cardButton(context.getString(R.string.clip_folder)) { actions.ask(clip, Question.WHICH_FOLDER) }, stretched(dp(30)))
        }, fullWidth().apply { topMargin = dp(4) })
    }

    private fun createAction(action: ClipAction): View {
        lateinit var button: View
        button = look.cardButton(context.getString(action.kind.label, action.moment(context)), STYLE_NORMAL) { start(action, button) }.apply {
            background = context.roundedBox(palette.background, 12)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        return button
    }

    private fun start(action: ClipAction, button: View) {
        if (host.perform(Start(action))) return actions.close()
        host.haptic(HapticFeedbackConstants.REJECT)
        host.tooltip.flash(button, context.getString(R.string.clip_no_app), 2500L)
    }

    private fun createDraft(picture: String) = context.row {
        addView(look.cardButton(context.getString(R.string.retouch_draft_resume), STYLE_ENTER) { retouch(picture) }, stretched(dp(32)).apply { marginEnd = dp(4) })
        addView(look.cardButton(context.getString(R.string.retouch_draft_drop)) {
            actions.change { ClipboardHistory.endRetouch(context, picture) }
        }, stretched(dp(32)))
    }

    private fun createEdit(clip: ClipboardHistory.Entry): View? = when {
        clip.imageFileName != null -> if (RetouchDrafts.has(context, clip.imageFileName)) null else look.cardButton(context.getString(R.string.retouch)) { retouch(clip.imageFileName) }
        ClipboardSettings.CLIP_EDIT.get(context) -> look.cardButton(context.getString(R.string.clip_edit)) {
            if (host.perform(EditClip(clip.id, clip.text))) actions.close()
        }
        else -> null
    }

    private fun retouch(picture: String) {
        // The picture that comes out of it is not this card's.
        actions.close()
        context.startActivity(
            // Without the second one, a picture left there earlier would come back in place of this.
            Intent(context, RetouchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(RetouchActivity.EXTRA_PICTURE, picture)
        )
    }

    private fun createFolders(clip: ClipboardHistory.Entry, folder: ClipFolder?, folders: List<ClipFolder>) = context.column {
        fun add(choice: View) = addView(choice, fullWidth(dp(32)).apply { topMargin = dp(4) })
        fun move(to: Int) = actions.change { ClipboardHistory.move(context, clip.id, to) }
        for (one in folders) if (one.id != clip.folder) add(look.folderName(one.name, one.color).apply {
            background = host.keyBackground(STYLE_NORMAL)
            setOnClickListener { move(one.id) }
        })
        if (folder != null) add(look.cardButton(context.getString(R.string.clip_folder_leave)) { move(ClipFolders.NONE) })
        add(look.cardButton(context.getString(R.string.clip_folder_new), STYLE_ENTER) { actions.askFolder(ClipFolders.NONE, clip.id) })
        add(look.cardButton(context.getString(R.string.cancel)) { actions.ask(clip, Question.WHAT_TO_DO) })
    }

    private fun createDeletion(clip: ClipboardHistory.Entry) = context.column {
        addView(look.boldText(context.getString(R.string.clip_forever_delete), 12f))
        addView(context.row {
            addView(look.cardButton(context.getString(R.string.del), STYLE_ENTER) {
                actions.change { actions.delete(clip.id) }
            }, stretched(dp(30)).apply { marginEnd = dp(4) })
            addView(look.cardButton(context.getString(R.string.cancel), onClick = actions::close), stretched(dp(30)))
        }, fullWidth().apply { topMargin = dp(6) })
    }
}
