package com.iannox.kibo.bar

import android.graphics.Rect
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.words.LanguageSettings

/** What can be done with a suggestion, over it once it is held. */
internal class SuggestionMenu(private val host: PanelHost, private val accentColor: () -> Int) {
    private val context = host.view.context
    private val menu = WordMenu(host)

    /** An emoji or a sum has only [onMore], and so do screen readers: it then runs at once. [onAdd] is null where there is nothing to add. */
    fun open(word: String, slot: View, onRemove: () -> Unit, onAdd: (() -> Unit)?, onMore: () -> Unit) {
        if (!SuggestionSlot.isWord(word) || !menu.isOfUse) return onMore()
        val rows = listOfNotNull(
            row(R.string.remove_suggestion, removalColorOn(host.palette.popupBg), onRemove),
            onAdd?.let { row(R.string.add_to_dictionary, accentColor(), it) },
            // Nearest to the finger: it is what is looked for most.
            row(R.string.more_words, accentColor(), onMore)
        )
        menu.open(listOf(rows), boundsOf(slot), above = true)
    }

    /** The skin tones of an emoji, [forms], over it; false where there is no choice. */
    fun openTones(forms: List<String>, slot: View, onPick: (String) -> Unit): Boolean {
        if (forms.size < 2 || !menu.isOfUse) return false
        val language = LanguageSettings.getActiveLanguage(context)
        val rows = forms.map { form ->
            // The name of the emoji says enough once.
            val name = EmojiData.nameOf(context, language, form).orEmpty().substringAfterLast(": ")
            WordMenu.Row("$form  $name") { onPick(form) }
        }
        menu.open(listOf(rows), boundsOf(slot), above = true)
        return true
    }

    fun close() = menu.close()

    private fun boundsOf(slot: View): Rect {
        val at = IntArray(2).also(slot::getLocationOnScreen)
        return Rect(at[0], at[1], at[0] + slot.width, at[1] + slot.height)
    }

    private fun row(label: Int, color: Int, onPick: () -> Unit) = WordMenu.Row(context.getString(label), color, isAction = true, onPick = onPick)
}
