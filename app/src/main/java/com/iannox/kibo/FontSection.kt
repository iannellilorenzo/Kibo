package com.iannox.kibo

import android.app.AlertDialog
import android.net.Uri
import android.view.Gravity
import android.view.View
import com.iannox.kibo.SettingsActivity.Companion.REQ_FONT
import com.iannox.kibo.fonts.FontReader

/** The fonts to choose from for the keys, each named in its own letters. */
internal class FontSection(private val activity: SettingsActivity) {
    val view = activity.column()

    init {
        build()
    }

    fun build() = with(activity) {
        view.removeAllViews()
        val picked = KiboPrefs.KEY_FONT.get(this)
        view.addView(titledSection(R.string.key_font, R.string.key_font_desc, topDp = 0))
        val fonts = KeyFonts.all(this)
        evenRows(fonts.map { (id, name) -> fontButton(id, name, id == picked) }).forEach(view::addView)
        fonts.find { it.first == picked && KeyFonts.isOwn(picked) }?.let { (id, name) ->
            val title = rowTitle(name).apply { layoutParams = stretched() }
            view.addView(withButton(title, smallButton(getString(R.string.delete)) { confirmDelete(id, name) }).apply { setPadding(0, 0, 0, dp(6)) })
        }
        view.addView(actionButton(getString(R.string.font_from_file), accent = false) { openFile(REQ_FONT) })
    }

    private fun rebuild() {
        build()
        activity.themeSection?.rebuild()
    }

    private fun fontButton(id: Int, name: String, picked: Boolean): View = with(activity) {
        textView(name, 13f, KeyFonts.find(this, id)?.letters) {
            gravity = Gravity.CENTER
            shrinkToFit(lines = if (' ' in name) 2 else 1)
            setPadding(dp(6), 0, dp(6), 0)
            paintChoice(picked, radiusDp = 20)
            isSelected = picked
            setOnClickListener { if (!picked) pick(id) }
        }
    }

    private fun pick(id: Int) {
        KiboPrefs.KEY_FONT.set(activity, id)
        rebuild()
    }

    private fun confirmDelete(id: Int, name: String) = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_theme, name))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                KeyFonts.delete(this, id)
                rebuild()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    fun onFilePicked(uri: Uri) = with(activity) {
        showNotice(getString(R.string.font_reading), NoticeTone.INFO)
        val reader = FontReader { resources.openRawResource(R.raw.brotli_dictionary).use { it.readBytes() } }
        inBackground({ contentResolver.openInputStream(uri)?.use(reader::read) }) { families ->
            when {
                families.isNullOrEmpty() ->
                    showNotice(getString(if (reader.isUnknownArchive) R.string.font_unknown_archive else R.string.font_not_found), NoticeTone.ERROR)
                families.size == 1 -> add(families[0])
                else -> AlertDialog.Builder(this)
                    .setTitle(getString(R.string.font_pick_family))
                    .setItems(families.map { it.name }.toTypedArray()) { _, i -> add(families[i]) }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .showStyled()
            }
        }
    }

    private fun add(font: FontReader.Family) = with(activity) {
        inBackground({ KeyFonts.add(this, font) ?: NO_LETTERS }) { id ->
            when (id) {
                null -> showNotice(getString(R.string.font_not_found), NoticeTone.ERROR)
                NO_LETTERS -> showNotice(getString(R.string.font_without_letters, font.name), NoticeTone.ERROR)
                else -> {
                    pick(id)
                    showNotice(getString(R.string.theme_added, font.name), NoticeTone.SUCCESS)
                }
            }
        }
    }

    private companion object {
        const val NO_LETTERS = -1
    }
}
