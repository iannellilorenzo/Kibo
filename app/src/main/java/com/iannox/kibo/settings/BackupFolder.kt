package com.iannox.kibo.settings

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.iannox.kibo.stickers.StickerArchive
import com.iannox.kibo.ui.orNull
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The files [AutoBackup] makes. */
internal enum class BackupKind(private val start: String, private val ending: String, val type: String) {
    SETTINGS("kibo_backup_", ".json", "application/json"),
    STICKERS("kibo_stickers_", ".zip", StickerArchive.MIME);

    fun nameAt(time: LocalDateTime): String = start + time.format(TIME) + ending

    /** When the one with this [name] was made, or null if it is something else. */
    fun madeAt(name: String): LocalDateTime? {
        // What follows the time is the number Android gives to a second one of the same minute.
        if (!name.startsWith(start) || !name.endsWith(ending)) return null
        val time = name.drop(start.length).take(TIME_CHARS)
        return if (TIME_SHAPE.matches(time)) orNull { LocalDateTime.parse(time, TIME) } else null
    }

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")
        val TIME_SHAPE = Regex("\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d")
        const val TIME_CHARS = 16
    }
}

/** One in the folder, also if another phone made it. */
internal class BackupCopy(val file: Uri, val kind: BackupKind, val madeAt: LocalDateTime, val bytes: Long)

/** Where the copies go. Each is known by what [write] gave it: files Kibo did not make are not its to delete. */
internal interface BackupFolder {
    /** Null if it could not. */
    fun write(name: String, type: String, content: (OutputStream) -> Unit): String?
    fun has(copy: String): Boolean
    fun delete(copy: String)
}

/** The [tree] the user let Kibo in. */
internal class DocumentFolder(context: Context, private val tree: Uri) : BackupFolder {
    private val resolver = context.contentResolver
    private val id = DocumentsContract.getTreeDocumentId(tree)

    override fun write(name: String, type: String, content: (OutputStream) -> Unit): String? {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val file = orNull { DocumentsContract.createDocument(resolver, folder, type, name) } ?: return null
        val written = orNull { resolver.openOutputStream(file)?.use(content) }
        if (written == null) delete(file.toString())
        return file.toString().takeIf { written != null }
    }

    override fun has(copy: String) = orNull {
        resolver.query(Uri.parse(copy), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.count > 0 }
    } == true

    /** The user may have done so already. */
    override fun delete(copy: String) {
        orNull { DocumentsContract.deleteDocument(resolver, Uri.parse(copy)) }
    }

    /** The last ones first; null if the folder can not be read. */
    fun copies(): List<BackupCopy>? = orNull {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use { row ->
            buildList {
                while (row.moveToNext()) {
                    val name = row.getString(1) ?: continue
                    val kind = BackupKind.entries.find { it.madeAt(name) != null } ?: continue
                    add(BackupCopy(DocumentsContract.buildDocumentUriUsingTree(tree, row.getString(0)), kind, kind.madeAt(name)!!, row.getLong(2)))
                }
            }.sortedByDescending { it.madeAt }
        }
    }
}
