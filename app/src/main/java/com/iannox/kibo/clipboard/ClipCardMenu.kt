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
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.pictures.RetouchActivity
import com.iannox.kibo.pictures.RetouchDrafts
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView

/** What can be done with a clip held, below its card. */
internal class ClipCardMenu(private val host: PanelHost, private val look: ClipLook, private val actions: Actions) {
    /** What an open card asks. */
    enum class Question { WHAT_TO_DO, WHICH_FOLDER, HOW_LONG, WHETHER_TO_DELETE }

    interface Actions {
        fun ask(clip: ClipboardHistory.Entry, question: Question)
        fun close()
        /** Closes the card, and shows what [change] did to the clips. */
        fun change(change: () -> Unit)
        fun askFolder(folder: Int, clips: List<Long>)
        fun pin(clip: Long)
        fun delete(clip: Long)
    }

    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    /** [clip] is in [folder], of the [folders] there are; [pieces] are what else can be pasted of it. [withText] if its card may cut it short. */
    fun create(
        question: Question, clip: ClipboardHistory.Entry, folder: ClipFolder?, folders: List<ClipFolder>, pieces: List<View>, withText: Boolean
    ): View = when (question) {
        Question.WHAT_TO_DO -> createActions(clip, folder, pieces, withText)
        Question.WHICH_FOLDER -> createFolders(clip, folder, folders)
        Question.HOW_LONG -> createDurations(clip)
        Question.WHETHER_TO_DELETE -> createDeletion(clip)
    }.apply {
        background = context.roundedBox(palette.keyBg, 14).apply { setStroke(dp(2), palette.keyEnterBg) }
        setPadding(dp(8), dp(8), dp(8), dp(8))
        // A finger that lands between two buttons would paste the clip.
        isClickable = true
    }

    private fun createActions(clip: ClipboardHistory.Entry, folder: ClipFolder?, pieces: List<View>, withText: Boolean) = context.column {
        fun add(row: View, heightDp: Int) = addView(row, fullWidth(dp(heightDp)).apply { bottomMargin = dp(6) })
        if (withText && (clip.text.length > SHOWN_WHOLE || '\n' in clip.text)) addView(context.textView(clip.text, 14f, color = palette.keyText) {
            maxLines = MAX_LINES
            ellipsize = TextUtils.TruncateAt.END
        }, fullWidth().apply { setMargins(dp(4), 0, dp(4), dp(8)) })
        val offered = ClipAction.offered(context, clip.code ?: clip.text, clip.createdAtMs).map(::createAction) + pieces
        if (offered.isNotEmpty()) add(look.strip(offered), 34)
        clip.imageFileName?.takeIf { RetouchDrafts.has(context, it) }?.let { add(createDraft(it), 34) }
        addView(context.row {
            fun tool(icon: Int, name: Int, onClick: () -> Unit) =
                addView(look.tool(icon, name, onClick = onClick), stretched(MATCH).apply { setMargins(dp(2), 0, dp(2), 0) })
            // Out of its folder, a clip is among the others again: too much for a button that says nothing of it.
            if (folder == null) tool(R.drawable.ic_clip_pin, if (clip.pinned) R.string.unpin else R.string.pin) { actions.change { actions.pin(clip.id) } }
            if (clip.pinned) tool(R.drawable.ic_clip_name, R.string.clip_name) {
                actions.close()
                ClipNameActivity.open(context, clip.id)
            }
            editOf(clip)?.let { (icon, name, edit) -> tool(icon, name, edit) }
            tool(R.drawable.ic_clip_folder, R.string.clip_folder) { actions.ask(clip, Question.WHICH_FOLDER) }
            if (clip.pinned && ClipboardSettings.CLIP_DURATIONS.get(context)) {
                tool(R.drawable.ic_clip_timer, R.string.clip_duration) { actions.ask(clip, Question.HOW_LONG) }
            }
            tool(R.drawable.ic_clip_delete, R.string.del) {
                if (ClipboardHistory.isForever(context, clip)) actions.ask(clip, Question.WHETHER_TO_DELETE) else actions.change { actions.delete(clip.id) }
            }
            tool(R.drawable.ic_set_close, R.string.dismiss, actions::close)
        }, fullWidth(dp(44)))
    }

    private fun createAction(action: ClipAction): View {
        lateinit var button: View
        button = look.cardButton(context.getString(action.kind.label, action.moment(context)), STYLE_NORMAL) { start(action, button) }.apply {
            background = context.roundedBox(palette.keyEnterBg, 12)
            setTextColor(palette.keyEnterText)
            setPadding(dp(12), 0, dp(12), 0)
            maxWidth = dp(240)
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

    /** The icon, the name and what it does. */
    private fun editOf(clip: ClipboardHistory.Entry): Triple<Int, Int, () -> Unit>? = when {
        clip.imageFileName != null ->
            if (RetouchDrafts.has(context, clip.imageFileName)) null else Triple(R.drawable.ic_sticker_edit, R.string.retouch) { retouch(clip.imageFileName) }
        ClipboardSettings.CLIP_EDIT.get(context) -> Triple(R.drawable.ic_clip_edit, R.string.clip_edit) {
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
        fun move(to: Int) = actions.change { ClipboardHistory.move(context, clip.id, to) }
        val places = buildList {
            for (one in folders) if (one.id != clip.folder) add(look.folderName(one.name, one.color).apply {
                background = context.roundedBox(palette.keyActionBg, 12)
                onTap(host) { move(one.id) }
            })
            if (folder != null) add(look.cardButton(context.getString(R.string.clip_folder_leave)) { move(ClipFolders.NONE) })
            add(look.cardButton(context.getString(R.string.clip_folder_new), STYLE_ENTER) { actions.askFolder(ClipFolders.NONE, listOf(clip.id)) })
            add(look.cardButton(context.getString(R.string.cancel)) { actions.ask(clip, Question.WHAT_TO_DO) })
        }
        context.evenRows(places, perRow = 2, heightDp = 36).forEach(::addView)
    }

    private fun createDurations(clip: ClipboardHistory.Entry) = context.column {
        addView(look.boldText(context.getString(R.string.clip_duration_title), 13f), fullWidth().apply { bottomMargin = dp(8) })
        val choices = ClipboardHistory.DURATIONS.map { lasts ->
            look.cardButton(context.getString(nameOf(lasts)), if (lasts == clip.lasts) STYLE_ENTER else STYLE_ACTION) {
                actions.change { ClipboardHistory.keepFor(context, clip.id, lasts) }
            }
        }
        val cancel = look.cardButton(context.getString(R.string.cancel)) { actions.ask(clip, Question.WHAT_TO_DO) }
        context.evenRows(choices + cancel, perRow = 2, heightDp = 36).forEach(::addView)
    }

    private fun nameOf(lasts: Int) = when (lasts) {
        ClipboardHistory.LIKE_OTHERS -> R.string.clip_duration_like_others
        ClipboardHistory.FOREVER -> R.string.clip_duration_forever
        60 -> R.string.clip_duration_hour
        24 * 60 -> R.string.clip_duration_day
        else -> R.string.clip_duration_week
    }

    private fun createDeletion(clip: ClipboardHistory.Entry) = context.column {
        addView(look.boldText(context.getString(R.string.clip_forever_delete), 13f))
        addView(context.row {
            addView(look.cardButton(context.getString(R.string.del), STYLE_ENTER) {
                actions.change { actions.delete(clip.id) }
            }, stretched(dp(36)).apply { marginEnd = dp(6) })
            addView(look.cardButton(context.getString(R.string.cancel), onClick = actions::close), stretched(dp(36)))
        }, fullWidth().apply { topMargin = dp(8) })
    }

    companion object {
        /** Of a clip shown whole. */
        const val MAX_LINES = 8
        private const val SHOWN_WHOLE = 60
    }
}
