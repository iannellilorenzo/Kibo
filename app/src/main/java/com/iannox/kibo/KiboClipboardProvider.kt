package com.iannox.kibo

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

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
        fun getUriForFile(context: Context, file: File): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.clipboardprovider")
                .appendPath("images")
                .appendPath(file.name)
                .build()
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Missing context")
        val fileName = uri.lastPathSegment ?: throw FileNotFoundException("Invalid URI")
        val dir = getImagesDir(ctx)
        val target = File(dir, fileName)
        if (!target.canonicalPath.startsWith(dir.canonicalPath) || !target.exists()) {
            throw FileNotFoundException("Clipboard image not found")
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
        val file = File(getImagesDir(ctx), fileName)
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