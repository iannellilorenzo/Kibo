package com.iannox.kibo.clipboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.iannox.kibo.qr.QrPictures
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.stickers.StickerDrafts
import com.iannox.kibo.stickers.StickerProjects
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.themes.ThemeFile
import java.io.File
import java.io.FileNotFoundException

/** Lets other apps read the clipboard's images, the stickers, the QR codes, and the theme or the pack of stickers being shared, one file at a time. */
class KiboClipboardProvider : ContentProvider() {

    companion object {
        fun getImagesDir(context: Context): File {
            val dir = File(context.createDeviceProtectedStorageContext().filesDir, "clipboard_images")
            if (!dir.exists()) {
                dir.mkdirs()
            }
            return dir
        }

        // The authority follows the application id, which differs between debug and release builds.
        fun getUriForFile(context: Context, file: File): Uri = uriOf(context, IMAGES, file)

        internal fun getUriForSticker(context: Context, file: File): Uri = uriOf(context, STICKERS, file)

        /** The name of the sticker [uri] is of, if [getUriForSticker] made it. */
        internal fun stickerOf(context: Context, uri: Uri): String? =
            uri.lastPathSegment?.takeIf { uri == getUriForSticker(context, File(it)) }

        /** For Kibo alone: what a sticker was made of is not for others. */
        internal fun getUriForProject(context: Context, file: File): Uri = uriInFolder(context, PROJECTS, file)

        /** The same for one left halfway. */
        internal fun getUriForDraft(context: Context, file: File): Uri = uriInFolder(context, DRAFTS, file)

        private fun uriInFolder(context: Context, kind: String, file: File): Uri =
            uriOf(context, kind, file.parentFile!!).buildUpon().appendPath(file.name).build()

        internal fun isFrom(context: Context, uri: Uri) = uri.authority == getUriForFile(context, File("")).authority

        internal fun getUriForCode(context: Context, file: File): Uri = uriOf(context, CODES, file)

        internal fun getUriForPack(context: Context, file: File): Uri = uriOf(context, PACKS, file)

        internal fun getUriForTheme(context: Context, file: File): Uri = uriOf(context, THEMES, file)

        private fun uriOf(context: Context, kind: String, file: File): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.clipboardprovider")
                .appendPath(kind)
                .appendPath(file.name)
                .build()

        private const val IMAGES = "images"
        private const val STICKERS = "stickers"
        private const val THEMES = "themes"
        private const val PACKS = "packs"
        private const val CODES = "codes"
        private const val PROJECTS = "projects"
        private const val DRAFTS = "drafts"
    }

    private fun folderOf(context: Context, uri: Uri) = when (uri.pathSegments.firstOrNull()) {
        THEMES -> ThemeFile.folder(context)
        PACKS -> StickerArchive.folder(context)
        CODES -> QrPictures.folder(context)
        PROJECTS -> File(StickerProjects.folder(context), uri.pathSegments[1])
        DRAFTS -> File(StickerDrafts.folder(context), uri.pathSegments[1])
        STICKERS -> Stickers.folder(context)
        else -> getImagesDir(context)
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = when (uri.pathSegments.firstOrNull()) {
        THEMES -> ThemeFile.MIME
        PACKS -> StickerArchive.MIME
        STICKERS, PROJECTS, DRAFTS -> Stickers.typeOf(uri.lastPathSegment.orEmpty())
        else -> "image/png"
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Missing context")
        val fileName = uri.lastPathSegment ?: throw FileNotFoundException("Invalid URI")
        val dir = folderOf(ctx, uri)
        val target = File(dir, fileName)
        if (!target.canonicalPath.startsWith(dir.canonicalPath) || !target.exists()) {
            throw FileNotFoundException("No such file")
        }
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val fileName = uri.lastPathSegment ?: return null
        val file = File(folderOf(ctx, uri), fileName)
        if (!file.exists()) return null

        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { idx ->
            when (cols[idx]) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}