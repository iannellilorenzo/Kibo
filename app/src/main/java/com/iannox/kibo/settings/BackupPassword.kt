package com.iannox.kibo.settings

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.stickers.writingField
import com.iannox.kibo.ui.checkBox
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.errorColor
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.startWriting

/** Asks, twice, for the password to lock a backup with; [confirm] says what comes after. */
internal fun SettingsActivity.askNewPassword(confirm: Int, onChosen: (String) -> Unit) {
    val first = passwordField(R.string.backup_password, EditorInfo.IME_ACTION_NEXT)
    val second = passwordField(R.string.backup_password_again, EditorInfo.IME_ACTION_DONE)
    PasswordDialog(this, R.string.backup_password_desc, confirm, listOf(first, second)) { dialog ->
        val password = first.text.toString()
        when {
            password.length < BackupLock.MIN_LENGTH -> dialog.tell(getString(R.string.backup_password_short, BackupLock.MIN_LENGTH))
            password != second.text.toString() -> dialog.tell(getString(R.string.backup_password_differs))
            else -> {
                dialog.close()
                onChosen(password)
            }
        }
    }.show()
}

/** Asks for the password of a [locked] backup, again if it is not that one, and hands over what was in it. */
internal fun SettingsActivity.askPasswordOf(locked: BackupLock, onOpened: (String) -> Unit) {
    val field = passwordField(R.string.backup_password, EditorInfo.IME_ACTION_DONE)
    PasswordDialog(this, R.string.backup_password_needed, R.string.import_settings, listOf(field)) { dialog ->
        dialog.wait(true)
        inBackground({ locked.open(field.text.toString()) }) { backup ->
            dialog.wait(false)
            if (backup == null) return@inBackground dialog.tell(getString(R.string.backup_password_wrong))
            dialog.close()
            onOpened(backup)
        }
    }.show()
}

private fun SettingsActivity.passwordField(hint: Int, action: Int) = writingField(hint, "", R.color.key_action_bg).apply {
    hideText(true)
    imeOptions = action or EditorInfo.IME_FLAG_NO_EXTRACT_UI
}

private fun EditText.hideText(hidden: Boolean) {
    val at = selectionEnd
    inputType = InputType.TYPE_CLASS_TEXT or
        if (hidden) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    // Android gives passwords the letters of a terminal, the hint included.
    typeface = Typeface.DEFAULT
    setSelection(at)
}

/** Stays open until [onConfirm] is happy with what is in the [fields]. */
private class PasswordDialog(
    private val page: SettingsActivity,
    private val advice: Int,
    private val confirm: Int,
    private val fields: List<EditText>,
    private val onConfirm: (PasswordDialog) -> Unit
) {
    private val problem = page.rowSubtitle("").apply {
        setTextColor(page.errorColor())
        visibility = View.GONE
    }
    private lateinit var dialog: AlertDialog
    private val button get() = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

    fun show() {
        dialog = AlertDialog.Builder(page)
            .setTitle(page.getString(R.string.backup_password_title))
            .setView(ScrollView(page).apply {
                addView(page.column {
                    setPadding(page.dp(20), page.dp(4), page.dp(20), 0)
                    addView(page.rowSubtitle(page.getString(advice), bottomDp = 12))
                    for (field in fields) addView(field, fullWidth().apply { bottomMargin = page.dp(8) })
                    addView(problem)
                    addView(page.checkBox(page.getString(R.string.backup_password_show)).apply {
                        setOnCheckedChangeListener { _, shown -> fields.forEach { it.hideText(!shown) } }
                    })
                })
            })
            .setPositiveButton(page.getString(confirm), null)
            .setNegativeButton(page.getString(R.string.cancel), null)
            .showStyled()
        dialog.startWriting(fields.first())
        // From the first of two, the keyboard goes on to the other.
        if (fields.size > 1) fields.first().setOnEditorActionListener(null)
        fields.last().setOnEditorActionListener { _, _, _ -> button.performClick() }
        button.setOnClickListener { onConfirm(this) }
    }

    fun tell(what: String) {
        problem.text = what
        problem.visibility = View.VISIBLE
    }

    fun wait(waiting: Boolean) {
        button.isEnabled = !waiting
        button.text = page.getString(if (waiting) R.string.backup_password_checking else confirm)
        if (waiting) problem.visibility = View.GONE
    }

    fun close() = dialog.dismiss()
}
