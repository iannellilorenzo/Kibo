package com.iannox.kibo.stickers.whatsapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException

/**
 * Where WhatsApp reads the [WhatsAppPacks], with the paths and the names it sets. The manifest lets in only the apps that
 * have its permission.
 */
class WhatsAppPackProvider : ContentProvider() {

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val context = context ?: return null
        val path = uri.pathSegments
        val cursor = when {
            path == listOf(METADATA) -> metadata(WhatsAppPacks.all(context))
            path.size == 2 && path[0] == METADATA -> metadata(listOfNotNull(WhatsAppPacks.find(context, path[1])))
            path.size == 2 && path[0] == STICKERS -> stickers(WhatsAppPacks.find(context, path[1]))
            else -> return null
        }
        cursor.setNotificationUri(context.contentResolver, uri)
        return cursor
    }

    private fun metadata(packs: List<WhatsAppPack>) = MatrixCursor(PACK_COLUMNS).apply {
        for (pack in packs) newRow()
            .add("sticker_pack_identifier", pack.id)
            .add("sticker_pack_name", pack.name)
            .add("sticker_pack_publisher", "Kibo")
            .add("sticker_pack_icon", WhatsAppPacks.TRAY)
            .add("image_data_version", pack.version.toString())
            .add("whatsapp_will_not_cache_stickers", 0)
            .add("animated_sticker_pack", if (pack.moves) 1 else 0)
    }

    private fun stickers(pack: WhatsAppPack?) = MatrixCursor(STICKER_COLUMNS).apply {
        for (item in pack?.items.orEmpty()) newRow()
            .add("sticker_file_name", item.picture)
            .add("sticker_emoji", item.emoji)
            .add("sticker_sound_file_name", item.sound.takeIf { item.hasSound })
    }

    override fun getType(uri: Uri): String? {
        val authority = uri.authority
        val path = uri.pathSegments
        return when (path.firstOrNull()) {
            METADATA -> "vnd.android.cursor.${if (path.size == 1) "dir" else "item"}/vnd.$authority.$METADATA"
            STICKERS -> "vnd.android.cursor.dir/vnd.$authority.$STICKERS"
            FILES -> when (uri.lastPathSegment?.substringAfterLast('.')) {
                "png" -> "image/png"
                "m4a" -> "audio/mp4"
                else -> "image/webp"
            }
            else -> null
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        // To write, Android asks for no permission here: what could be read that way would be open to any app.
        if (mode != "r") throw FileNotFoundException("Only to be read")
        val path = uri.pathSegments
        val file = context?.takeIf { path.size == 3 && path[0] == FILES }?.let { WhatsAppPacks.file(it, path[1], path[2]) }
        return ParcelFileDescriptor.open(file ?: throw FileNotFoundException("No such file"), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private const val METADATA = "metadata"
        private const val STICKERS = "stickers"
        private const val FILES = "stickers_asset"

        private val PACK_COLUMNS = arrayOf(
            "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon", "android_play_store_link",
            "ios_app_download_link", "sticker_pack_publisher_email", "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
            "sticker_pack_license_agreement_website", "image_data_version", "whatsapp_will_not_cache_stickers", "animated_sticker_pack"
        )
        private val STICKER_COLUMNS = arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text", "sticker_sound_file_name")

        fun authority(context: Context) = "${context.packageName}.whatsapp"

        /** Has WhatsApp look at a pack that changed. */
        internal fun tellChanged(context: Context, pack: WhatsAppPack) = context.contentResolver.notifyChange(
            Uri.Builder().scheme("content").authority(authority(context)).appendPath(METADATA).appendPath(pack.id).build(), null
        )
    }
}
