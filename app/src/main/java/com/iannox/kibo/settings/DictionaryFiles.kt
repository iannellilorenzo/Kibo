package com.iannox.kibo.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ifStillOpen
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.KiboDictionary
import com.iannox.kibo.words.KiboDictionaryLoader

/** A dictionary file the user picked. [isKibo] when it is one of Kibo's own, which knows its [language]. */
internal class PickedDictionary(val name: String, val bytes: ByteArray, val language: String, val isKibo: Boolean)

/** Kibo has no network: the browser downloads the file, which is then imported like any other. */
internal fun Activity.downloadDictionary(language: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KiboDictionary.address(language))))
    } catch (_: ActivityNotFoundException) {
        showNotice(getString(R.string.no_browser), NoticeTone.ERROR)
    }
}

/** Any file, where browsers leave theirs. */
internal fun pickDownload(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
    .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"))

/** Hands [onRead] the dictionary at [uri], or tells the user that it can not be read. */
internal fun Activity.readDictionary(uri: Uri, onRead: (PickedDictionary) -> Unit) = inBackground({
    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
    val kibo = KiboDictionary.read(bytes)
    // A dictionary tagged with every language mixes them up ("pero" in Italian), so the dialog
    // starts from the one it is for.
    if (kibo == null) PickedDictionary(fileNameOf(uri), bytes, ImportedDictionaries.languageOf(this, bytes), isKibo = false)
    else PickedDictionary("Kibo · " + KeyboardLayouts.spaceLabel(kibo.language), bytes, kibo.language, isKibo = true)
}) { file ->
    if (file != null) onRead(file)
    else showNotice(getString(R.string.dictionary_unreadable), NoticeTone.ERROR, title = getString(R.string.dictionary_import_failed))
}

/**
 * Adds [file] for these [languages] and says how it went, of what went well only if it [tellsOfSuccess]. [onAdded] comes as
 * soon as it is among the others.
 */
internal fun Activity.importDictionary(
    file: PickedDictionary, languages: Set<String>, tellsOfSuccess: Boolean = true, onAdded: () -> Unit
) = inBackground({
    ImportedDictionaries.import(this, file.bytes, file.name, languages)?.also { KiboDictionaryLoader.reloadAllAsync(this) }
}) { imported ->
    if (imported == null) {
        val reason = if (file.name.endsWith(".dict", ignoreCase = true)) R.string.dictionary_unsupported else R.string.dictionary_unreadable
        showNotice(getString(reason), NoticeTone.ERROR, title = getString(R.string.dictionary_import_failed))
        return@inBackground
    }
    onAdded()
    afterLoad {
        if (imported.fileName in KiboDictionaryLoader.leftOut) {
            showNotice(getString(R.string.dict_not_loaded), NoticeTone.ERROR, title = imported.displayName)
        } else if (tellsOfSuccess) {
            showNotice(
                resources.getQuantityString(R.plurals.dictionary_ready, imported.wordCount, imported.wordCount, imported.displayName),
                NoticeTone.SUCCESS,
                title = getString(R.string.dictionary_imported)
            )
        }
    }
}

/** Runs [block] once the dictionaries being loaded are in use. */
internal fun Activity.afterLoad(block: () -> Unit) = KiboDictionaryLoader.runAfterLoad { ifStillOpen(block) }

/** What the app it comes from calls the file at [uri]. */
internal fun Context.fileNameOf(uri: Uri): String {
    val name = orNull {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }
    return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "dictionary.txt"
}
