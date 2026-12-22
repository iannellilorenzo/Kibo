package com.iannox.kibo

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

internal fun SettingsActivity.createPlainCard(title: Int, icon: Int, summary: Int, body: LinearLayout): View {
    val card = createCardContainer()
    card.addView(createCardHeader().apply { addView(cardTitle(getString(title))) })
    card.addView(body)
    addSection(title, icon, summary, card, body)
    return card
}

internal fun SettingsActivity.createLockableGroupCard(
    title: Int,
    icon: Int,
    summary: Int,
    body: LinearLayout,
    group: KiboPrefs.SettingsGroup,
    withPreview: Boolean = false,
    onApplyExtraState: (Boolean) -> Unit = {}
): LinearLayout {
    var locked = KiboPrefs.isGroupLocked(this, group)
    val card = createCardContainer()
    val header = createCardHeader()
    header.addView(cardTitle(getString(title)))

    lateinit var menu: CardMenu
    fun renderLockState() {
        setViewTreeEnabled(body, !locked)
        onApplyExtraState(locked)
        menu.renderLock(locked)
    }
    menu = CardMenu(
        activity = this,
        title = getString(title),
        previewHost = if (withPreview) body else null,
        isLocked = { locked },
        onToggleLock = {
            locked = !locked
            KiboPrefs.setGroupLocked(this, group, locked)
            renderLockState()
        },
        onReset = {
            KiboPrefs.resetGroup(this, group)
            KiboPrefs.syncToRust(this)
            // Every row on screen was built from the old values.
            recreate()
        }
    )

    renderLockState()
    header.addView(menu.view)
    card.addView(header)
    card.addView(body)
    addSection(title, icon, summary, card, body)
    return card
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
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(4) }
        setOnClickListener { onToggleLock() }
    }

    private val more = TextView(activity).apply {
        text = "\u22EE"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(activity.uiColor(R.color.key_text))
        background = activity.rippleBackground(18)
        contentDescription = activity.getString(R.string.page_options, title)
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        setOnClickListener { showMenu(it) }
    }

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(badge)
        addView(more)
    }

    fun renderLock(locked: Boolean) {
        badge.visibility = if (locked) View.VISIBLE else View.GONE
    }

    // A plain PopupWindow opens noticeably faster than PopupMenu, which inflates a themed list.
    private fun showMenu(anchor: View) {
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val popup = PopupWindow(
            list,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(activity.roundedBox(activity.uiColor(R.color.key_action_bg), 16))
            elevation = activity.dp(8).toFloat()
        }
        fun item(label: String, enabled: Boolean = true, action: () -> Unit) {
            list.addView(TextView(activity).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(activity.uiColor(R.color.key_text))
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
            item(activity.getString(if (preview == null) R.string.show_preview else R.string.hide_preview), action = ::togglePreview)
        }
        item(activity.getString(if (isLocked()) R.string.unlock_section else R.string.lock_section), action = onToggleLock)
        item(activity.getString(R.string.reset_to_defaults), enabled = !isLocked(), action = ::confirmReset)
        activity.openCardMenu = popup
        popup.showAsDropDown(anchor, 0, 0, Gravity.END)
    }

    private fun togglePreview() {
        val host = previewHost ?: return
        val shown = preview
        if (shown != null) {
            host.removeView(shown)
            activity.keyboardPreviews.remove(shown)
            preview = null
        } else {
            preview = activity.createKeyboardPreview().also { host.addView(it, 0) }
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

private fun SettingsActivity.createKeyboardPreview(): KeyboardPreviewView = KeyboardPreviewView(this).apply {
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(14) }
    contentDescription = getString(R.string.keyboard_preview)
    onLetterTap = ::pickCornerCharFromPreview
    onToolbarTap = { pages.open(R.string.page_toolbar) }
    keyboardPreviews.add(this)
}

private fun SettingsActivity.addSection(title: Int, icon: Int, summary: Int, card: View, body: LinearLayout) {
    body.background = roundedBox(uiColor(R.color.key_bg), 26)
    body.setPadding(dp(18), dp(16), dp(18), dp(16))
    pages.add(SettingsSection(title, icon, summary, card, body))
}

private fun SettingsActivity.createCardContainer() = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(20) }
}

/** The page title row; its back arrow shows while the page is open on its own. */
private fun SettingsActivity.createCardHeader() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(dp(2), 0, 0, 0)
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(12) }
    addView(iconButton(R.drawable.ic_set_back, getString(R.string.back)) { pages.goHome() }.apply {
        tag = SettingsPages.BACK_TAG
        visibility = View.GONE
        (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6)
    })
}
