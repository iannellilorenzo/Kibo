package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.themes.isNight

/**
 * The look of Kibo's own screens, in the app language. AMOLED is forced dark, so the values-night
 * colors apply in any system mode, with pure black surfaces instead of Material You's dark greys.
 */
object ScreenTheme {
    private const val AMOLED_CARD = 0xFF101010.toInt()
    private const val AMOLED_CONTROL = 0xFF262626.toInt()
    private const val MAX_TITLE_LINES = 4

    /** Call from [Activity.attachBaseContext], before anything reads resources or the theme. */
    fun applyTo(activity: Activity, base: Context) {
        // An activity takes one override only, so the app language goes in with the dark mode.
        val language = AppLanguage.override(base)
        val amoled = ScreenSettings.SETTINGS_AMOLED.get(base)
        if (language == null && !amoled) return
        val override = language ?: Configuration()
        if (amoled) {
            val systemUiMode = base.resources.configuration.uiMode
            override.uiMode =
                (systemUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        activity.applyOverrideConfiguration(override)
    }

    fun color(context: Context, id: Int): Int {
        if (ScreenSettings.SETTINGS_AMOLED.get(context)) {
            when (id) {
                R.color.kb_background -> return Color.BLACK
                R.color.key_bg -> return AMOLED_CARD
                R.color.key_action_bg -> return AMOLED_CONTROL
            }
        }
        return context.getColor(id)
    }

    /**
     * The framework paints dialogs with Material You's floating grey whatever the activity's
     * colors are. Same 28dp corners and 16dp inset as the platform's; the outline keeps a
     * near-black dialog apart from the black screen under its dim.
     */
    fun styleDialog(dialog: Dialog) {
        val context = dialog.context
        // The platform cuts a title at two lines, which large fonts go past.
        @SuppressLint("DiscouragedApi") // There is no other name for it.
        val titleId = Resources.getSystem().getIdentifier("alertTitle", "id", "android")
        dialog.findViewById<TextView>(titleId)?.apply {
            // It sets those two itself when it finds its single line too short.
            isSingleLine = false
            maxLines = MAX_TITLE_LINES
        }
        if (!ScreenSettings.SETTINGS_AMOLED.get(context)) return
        val density = context.resources.displayMetrics.density
        val shape = GradientDrawable().apply {
            cornerRadius = 28 * density
            setColor(AMOLED_CARD)
            setStroke(density.toInt().coerceAtLeast(1), AMOLED_CONTROL)
        }
        dialog.window?.setBackgroundDrawable(InsetDrawable(shape, (16 * density).toInt()))
    }
}

/** [AlertDialog.Builder.show] for Kibo's own screens, in their AMOLED colors when that is on. */
fun AlertDialog.Builder.showStyled(): AlertDialog = show().also(ScreenTheme::styleDialog)

/** For a dialog that is there for its [field]: the keyboard comes up with it, and its Done confirms. */
fun AlertDialog.startWriting(field: EditText) {
    window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    field.requestFocus()
    // On more lines, Enter goes to the next one.
    if (field.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return
    field.setOnEditorActionListener { _, _, _ -> getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
}

/** Material 3 error, which the keyboard also uses for removing suggestions. */
fun Context.errorColor(): Int = if (isNight()) 0xFFF2B8B5.toInt() else 0xFFB3261E.toInt()

/** A color for Kibo's own screens, which the AMOLED option turns pure black. */
fun Context.uiColor(id: Int): Int = ScreenTheme.color(this, id)
