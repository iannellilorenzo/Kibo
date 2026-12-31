package com.iannox.kibo.settings

import android.content.Context
import android.graphics.BitmapFactory
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePhotos
import com.iannox.kibo.ui.orNull
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** The photos of the themes and the [icons][OwnIcon] of the user in a backup, under the numbers the settings know them by. */
internal object PicturesBackup {
    private const val PHOTOS = "photos"
    private const val ICONS = "icons"
    private const val NUMBER = "number"
    private const val PICTURE = "picture"
    private const val MOTION = "motion"
    private const val ORIGINAL = "original"
    private const val PLACING = "placing"

    // More than any of those Kibo saves.
    private const val MAX_PIXELS = 8_000_000L

    /** Of all that moves: written as text, the whole file has to fit in the memory more than once. */
    private const val MAX_MOTION_BYTES = 12 * 1024 * 1024

    /** How many photos that move would stand still in a backup. */
    fun stoppedIn(context: Context): Int {
        var room = MAX_MOTION_BYTES.toLong()
        return OwnThemes.photosIn(OwnThemes.stored(context)).count { photo ->
            val bytes = ThemePhotos.motionBytes(context, photo)
            (bytes > room).also { if (!it) room -= bytes }
        }
    }

    /** Null if there are none. */
    fun export(context: Context): JSONObject? {
        val photos = JSONArray()
        var room = MAX_MOTION_BYTES
        for (photo in OwnThemes.photosIn(OwnThemes.stored(context))) {
            val picture = ThemePhotos.read(context, photo) ?: continue
            // Past the limit they are there all the same, standing still.
            val motion = ThemePhotos.readMotion(context, photo)?.takeIf { it.size <= room }
            room -= motion?.size ?: 0
            photos.put(entry(photo, picture).put(MOTION, motion?.let(::encoded)))
        }
        val icons = JSONArray()
        for (icon in OwnIcon.all(context)) {
            val entry = entry(icon, OwnIcon.read(context, icon) ?: continue)
            OwnIcon.readDesign(context, icon)?.let { (original, placing) -> entry.put(ORIGINAL, encoded(original)).put(PLACING, placing) }
            icons.put(entry)
        }
        if (photos.length() + icons.length() == 0) return null
        return JSONObject().put(PHOTOS, photos).put(ICONS, icons)
    }

    private fun entry(number: Long, picture: ByteArray) = JSONObject().put(NUMBER, number).put(PICTURE, encoded(picture))

    private fun encoded(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    /**
     * Adds the ones that are not here yet, of the photos only those [wanted] by a theme. Returns how many: one
     * the phone has no room for does not keep the rest of the backup out.
     */
    fun import(context: Context, pictures: JSONObject, wanted: Set<Long>, isPicture: (ByteArray) -> Boolean): Int {
        val photos = entries(pictures, PHOTOS).count { (number, entry) ->
            if (number !in wanted || ThemePhotos.exists(context, number)) return@count false
            val picture = bytes(entry, PICTURE)?.takeIf(isPicture) ?: return@count false
            orNull { ThemePhotos.restore(context, number, picture, bytes(entry, MOTION)) } != null
        }
        val here = OwnIcon.all(context)
        val icons = entries(pictures, ICONS).count { (number, entry) ->
            if (number in here) return@count false
            val picture = bytes(entry, PICTURE)?.takeIf(isPicture) ?: return@count false
            val original = bytes(entry, ORIGINAL)?.takeIf(isPicture)
            val placing = entry.optJSONObject(PLACING)
            val design = if (original != null && placing != null) original to placing else null
            orNull { OwnIcon.restore(context, number, picture, design) } != null
        }
        return photos + icons
    }

    fun count(pictures: JSONObject): Int = entries(pictures, PHOTOS).size + entries(pictures, ICONS).size

    fun itemsHere(context: Context): List<BackupItem> =
        OwnThemes.photosIn(OwnThemes.stored(context)).filter { ThemePhotos.exists(context, it) }.map { BackupItem(PHOTOS + it, "") { ThemePhotos.read(context, it) } } +
            OwnIcon.all(context).map { BackupItem(ICONS + it, "") { OwnIcon.read(context, it) } }

    /** Those not here yet. */
    fun newOf(context: Context, pictures: JSONObject): List<BackupItem> {
        val icons = OwnIcon.all(context)
        fun items(key: String, isNew: (Long) -> Boolean) = entries(pictures, key).filter { (number, _) -> isNew(number) }
            .map { (number, entry) -> BackupItem(key + number, "") { bytes(entry, PICTURE) } }
        return items(PHOTOS) { !ThemePhotos.exists(context, it) } + items(ICONS) { it !in icons }
    }

    /** The [pictures] without those in [leftOut], null if none is left. */
    fun without(pictures: JSONObject, leftOut: Set<String>): JSONObject? {
        for (key in listOf(PHOTOS, ICONS)) {
            pictures.put(key, JSONArray(entries(pictures, key).filter { (number, _) -> key + number !in leftOut }.map { (_, entry) -> entry }))
        }
        return pictures.takeIf { count(it) > 0 }
    }

    private fun entries(pictures: JSONObject, key: String): List<Pair<Long, JSONObject>> {
        val array = pictures.optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull(array::optJSONObject).map { it.optLong(NUMBER) to it }.filter { (number, _) -> number > 0 }
    }

    private fun bytes(entry: JSONObject, key: String): ByteArray? =
        entry.optString(key).takeIf { it.isNotEmpty() }?.let { orNull { Base64.getDecoder().decode(it) } }

    /** Looks only at its size: the file may have been edited by hand, and the keyboard would open it each time. */
    fun isPicture(bytes: ByteArray): Boolean {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        return size.outWidth > 0 && size.outHeight > 0 && size.outWidth.toLong() * size.outHeight <= MAX_PIXELS
    }
}
