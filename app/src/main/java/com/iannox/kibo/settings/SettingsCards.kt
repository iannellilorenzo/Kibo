package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import com.iannox.kibo.EngineSettings
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.cardTitle
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.iconButton
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setTreeEnabled
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor

/** A page that neither locks nor resets as a whole; [key] is its name in what is stored. */
internal fun SettingsActivity.plainCard(key: String, title: Int, icon: Int, summary: Int, body: LinearLayout): View =
    card(key, title, icon, summary, body, menu = null)

/** The rows of a page that mean something only while other settings say so. */
internal class DependentRows {
    private val rules = ArrayList<() -> Unit>()

    fun <V : View> add(row: V, applies: () -> Boolean): V = row.also { rules += { it.setTreeEnabled(applies()) } }

    /** [row] is not even there when it does not apply. */
    fun <V : View> addHidden(row: V, applies: () -> Boolean): V = row.also { rules += { (it.context as SettingsActivity).pages.setShown(it, applies()) } }

    /** [row] is of no use without the suggestion bar. */
    fun <V : View> ofSuggestionBar(page: SettingsActivity, row: V, applies: () -> Boolean = { true }) =
        add(row) { SuggestionSettings.SUGGESTIONS_ENABLED.get(page) && applies() }

    fun refresh() {
        for (rule in rules) rule()
    }
}

/**
 * [refreshRows] sets what depends on other settings and on the theme. It runs whenever either may have
 * changed, and may enable rows: a locked page is disabled again after it.
 */
internal fun SettingsActivity.lockableCard(
    title: Int,
    icon: Int,
    summary: Int,
    body: LinearLayout,
    group: SettingsGroup,
    withPreview: Boolean = false,
    refreshRows: () -> Unit = {}
): View {
    var locked = group.isLocked(this)
    lateinit var menu: CardMenu
    fun refresh() {
        refreshRows()
        if (locked) body.setTreeEnabled(false)
    }
    fun renderLockState() {
        if (!locked) body.setTreeEnabled(true)
        refresh()
        menu.renderLock(locked)
    }
    themeDependentRefreshers += ::refresh
    menu = CardMenu(
        activity = this,
        title = getString(title),
        previewHost = if (withPreview) body else null,
        isLocked = { locked },
        onToggleLock = {
            locked = !locked
            group.setLocked(this, locked)
            renderLockState()
        },
        onReset = {
            group.reset(this)
            EngineSettings.sync(this)
            // Every row on screen was built from the old values.
            recreate()
        }
    )
    renderLockState()
    return card(group.name, title, icon, summary, body, menu.view)
}

private fun SettingsActivity.card(key: String, title: Int, icon: Int, summary: Int, body: LinearLayout, menu: View?): View {
    body.background = roundedBox(uiColor(R.color.key_bg), 26)
    body.setPadding(dp(18), dp(16), dp(18), dp(16))
    return column {
        layoutParams = fullWidth().apply { bottomMargin = dp(20) }
        addView(cardHeader(title, menu))
        addView(body)
        pages.add(SettingsSection(key, title, icon, summary, this, body))
    }
}

/** The page title row; its back arrow shows while the page is open on its own. */
private fun SettingsActivity.cardHeader(title: Int, menu: View?) = row {
    setPadding(dp(2), 0, 0, 0)
    layoutParams = fullWidth().apply { bottomMargin = dp(12) }
    addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { pages.goHome() }.margins { marginEnd = dp(6) }.apply {
        tag = SettingsPages.BACK_TAG
        isVisible = false
    })
    addView(cardTitle(getString(title)))
    menu?.let(::addView)
}

/**
 * A card's header controls: a lock badge while the card is locked (tap to unlock) and a ⋮ menu
 * with the keyboard preview, reset and lock, so the header stays one button wide.
 */
private class CardMenu(
    private val activity: SettingsActivity,
    private val title: String,
    private val previewHost: LinearLayout?,
    private val isLocked: () -> Boolean,
    private val onToggleLock: () -> Unit,
    private val onReset: () -> Unit
) {
    private var preview: KeyboardPreviewView? = null

    private val badge = ImageView(activity).apply {
        setImageResource(R.drawable.ic_lock_closed)
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(activity.uiColor(R.color.key_enter_text))
        background = activity.roundedBox(activity.uiColor(R.color.key_enter_bg), 16)
        contentDescription = activity.getString(R.string.unlock_page, title)
        layoutParams = square(dp(32)).apply { marginEnd = dp(4) }
        setOnClickListener { onToggleLock() }
    }

    private val more = activity.textView("\u22EE", 22f, Typeface.DEFAULT_BOLD) {
        gravity = Gravity.CENTER
        background = activity.rippleBackground(18)
        contentDescription = activity.getString(R.string.page_options, title)
        layoutParams = square(dp(36))
        setOnClickListener { showMenu(it) }
    }

    val view: View = activity.row {
        addView(badge)
        addView(more)
    }

    fun renderLock(locked: Boolean) {
        badge.isVisible = locked
    }

    // A plain PopupWindow opens noticeably faster than PopupMenu, which inflates a themed list.
    private fun showMenu(anchor: View) {
        val list = activity.column { setPadding(0, dp(6), 0, dp(6)) }
        val popup = PopupWindow(list, WRAP, WRAP, true).apply {
            setBackgroundDrawable(activity.roundedBox(activity.uiColor(R.color.key_action_bg), 16))
            elevation = activity.dp(8).toFloat()
        }
        fun item(label: Int, enabled: Boolean = true, action: () -> Unit) {
            list.addView(activity.textView(activity.getString(label), 15f) {
                minWidth = dp(200)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                background = activity.rippleBackground(0)
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.4f
                setOnClickListener {
                    popup.dismiss()
                    action()
                }
            })
        }
        if (previewHost != null) {
            item(if (preview == null) R.string.show_preview else R.string.hide_preview) { togglePreview(previewHost) }
        }
        item(if (isLocked()) R.string.unlock_section else R.string.lock_section, action = onToggleLock)
        item(R.string.reset_to_defaults, enabled = !isLocked(), action = ::confirmReset)
        activity.openCardMenu = popup
        popup.showAsDropDown(anchor, 0, 0, Gravity.END)
    }

    private fun togglePreview(host: LinearLayout) {
        val shown = preview
        if (shown != null) {
            host.removeView(shown)
            activity.keyboardPreviews.remove(shown)
            preview = null
        } else {
            preview = activity.keyboardPreview(besideThemes = activity.themeSection?.view?.parent == host).also { host.addView(it, 0) }
        }
    }

    private fun confirmReset() {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.reset_page, title))
            .setMessage(activity.getString(R.string.reset_page_message))
            .setPositiveButton(activity.getString(R.string.reset)) { _, _ -> onReset() }
            .setNegativeButton(activity.getString(R.string.cancel), null)
            .showStyled()
    }
}

private fun SettingsActivity.keyboardPreview(besideThemes: Boolean) = KeyboardPreviewView(this).apply {
    layoutParams = fullWidth().apply { bottomMargin = dp(14) }
    contentDescription = getString(R.string.keyboard_preview)
    onLetterTap = ::pickCornerCharFromPreview
    onToolbarTap = { pages.open(R.string.page_toolbar) }
    // Beside the themes it shows the one being picked, maybe not the one of the moment.
    if (besideThemes) themeSlot = { shownThemeSlot }
    keyboardPreviews.add(this)
}
