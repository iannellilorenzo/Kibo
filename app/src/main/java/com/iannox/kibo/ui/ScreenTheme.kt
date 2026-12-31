package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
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

    /** In the [style][UiStyle] of the screens, for one of them. */
    fun color(context: Context, id: Int): Int = when (id) {
        R.color.kb_background -> coat(context).page
        R.color.key_bg -> coat(context).surface
        R.color.key_action_bg -> coat(context).action
        else -> context.getColor(id)
    }

    internal fun coat(context: Context): StyleCoat {
        val plain = plainCoat(context)
        val style = if (context.isScreen()) BoxLook.ofScreens(context).style else UiStyle.MATERIAL
        // Every box of a page asks for its colors.
        if (style == UiStyle.MATERIAL) return plain
        return plain.dressed(style, context.getColor(R.color.key_enter_bg), context.getColor(R.color.key_text))
    }

    /** Those of the theme, whatever the style. */
    internal fun plainCoat(context: Context): StyleCoat =
        if (ScreenSettings.SETTINGS_AMOLED.get(context)) StyleCoat(Color.BLACK, AMOLED_CARD, AMOLED_CONTROL)
        else StyleCoat(context.getColor(R.color.kb_background), context.getColor(R.color.key_bg), context.getColor(R.color.key_action_bg))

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
        val isAmoled = ScreenSettings.SETTINGS_AMOLED.get(context)
        val isStyled = BoxLook.of(context).style != UiStyle.MATERIAL
        if (isStyled && dialog is AlertDialog) {
            styleButtons(dialog)
            dialog.listView?.styleMarks()
        }
        if (!isAmoled && !isStyled) return
        val shape = context.roundedBox(context.uiColor(R.color.key_bg), 28, isFloating = true)
        if (isAmoled) shape.setStroke(context.dp(1), AMOLED_CONTROL)
        dialog.window?.setBackgroundDrawable(InsetDrawable(shape, context.dp(16)))
    }

    /** Bare words otherwise, with nothing for a style to show on. */
    private fun styleButtons(dialog: AlertDialog) = with(dialog.context) {
        for (which in listOf(AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE)) {
            val button = dialog.getButton(which)?.takeIf { it.isVisible } ?: continue
            val isMain = which == AlertDialog.BUTTON_POSITIVE
            val box = rippleBackground(18, uiColor(if (isMain) R.color.key_enter_bg else R.color.key_action_bg))
            // As tall to the finger as Android has them, but not to the eye: they would be over the edge of the dialog.
            button.background = InsetDrawable(box, 0, dp(6), 0, dp(6))
            button.setTextColor(uiColor(if (isMain) R.color.key_enter_text else R.color.key_text))
            button.stateListAnimator = null
            button.setPadding(dp(16), dp(8), dp(16), dp(8))
            BoxLook.of(this).center(button)
            button.margins { marginStart = dp(8) }
        }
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
