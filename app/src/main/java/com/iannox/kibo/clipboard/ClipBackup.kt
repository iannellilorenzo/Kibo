package com.iannox.kibo.clipboard

import android.content.Context
import com.iannox.kibo.prefs.ENTRY_SEP
import com.iannox.kibo.prefs.nextId
import com.iannox.kibo.settings.BackupItem
import com.iannox.kibo.ui.orNull
import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** The pinned clips the user lets a backup carry, with the folders they are in. */
internal object ClipBackup {
    private val PNG_START = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
    private val FINGERPRINT = Regex("[0-9a-f]{24}")

    /** Null if there are none. */
    fun export(context: Context): JSONObject? {
        val clips = ClipboardHistory.entries(context).filter { it.pinned && it.inBackup }.ifEmpty { return null }
        val folders = ClipFolders.all(context).filter { folder -> clips.any { it.folder == folder.id } }
        return JSONObject()
            .put("forever", ClipboardSettings.CLIP_PINNED_FOREVER.get(context))
            .put("folders", JSONArray(folders.map {
                JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("forever", it.keepsForever)
            }))
            .put("items", JSONArray(clips.mapNotNull { write(context, it) }))
    }

    private fun write(context: Context, clip: ClipboardHistory.Entry): JSONObject? {
        val item = JSONObject().put("folder", clip.folder).putOpt("name", clip.name).put("lasts", clip.lasts)
        if (clip.imageFileName == null) return item.put("text", clip.text)
        val picture = orNull { File(KiboClipboardProvider.getImagesDir(context), clip.imageFileName).readBytes() } ?: return null
        return item
            .put("picture", Base64.getEncoder().encodeToString(picture))
            .put("fingerprint", clip.imageFingerprint)
            .putOpt("code", clip.code)
    }

    /** Adds what [export] wrote to what is pinned here. A folder with a name already here is that one. Returns how many clips are new. */
    fun import(context: Context, saved: JSONObject): Int {
        // On alone: where they stayed, nothing asked for a timer to take them away.
        if (saved.optBoolean("forever") && count(saved) > 0) ClipboardHistory.keepPinnedForever(context, true)
        val folders = objects(saved, "folders").associate { it.optInt("id") to folderLike(context, it) }
        val pictures = HashMap<String, ByteArray>()
        val clips = objects(saved, "items").mapNotNull { read(it, folders, pictures) }
        return ClipboardHistory.restore(context, clips, pictures)
    }

    fun count(saved: JSONObject): Int = objects(saved, "items").size

    /** Those not pinned here yet: what each says, or its picture. */
    fun newOf(context: Context, saved: JSONObject): List<BackupItem> {
        val here = ClipboardHistory.entries(context).filter { it.pinned }.mapTo(HashSet()) { it.dedupeKey }
        return objects(saved, "items")
            .filter { here.add(idOf(it)) }
            .map { item ->
                val picture = item.optString("picture").ifEmpty { null }
                BackupItem(idOf(item), item.optString("text"), picture = picture?.let { { orNull { Base64.getDecoder().decode(it) } } })
            }
    }

    /** The [saved] ones without those in [leftOut], nor the folders that only they were in. */
    fun without(saved: JSONObject, leftOut: Set<String>): JSONObject {
        val items = objects(saved, "items").filter { idOf(it) !in leftOut }
        val folders = items.mapTo(HashSet()) { it.optInt("folder") }
        return saved.put("items", JSONArray(items)).put("folders", JSONArray(objects(saved, "folders").filter { it.optInt("id") in folders }))
    }

    /** As [ClipboardHistory.Entry.dedupeKey] would be. */
    private fun idOf(item: JSONObject) = if (item.has("picture")) "IMG:${item.optString("fingerprint")}" else "TXT:${item.optString("text")}"

    private fun objects(saved: JSONObject, key: String): List<JSONObject> =
        saved.optJSONArray(key)?.let { all -> (0 until all.length()).mapNotNull(all::optJSONObject) }.orEmpty()

    private fun folderLike(context: Context, saved: JSONObject): Int {
        val name = saved.optString("name")
        val forever = saved.optBoolean("forever")
        val here = ClipFolders.all(context).find { it.name.equals(name, ignoreCase = true) }
        return when {
            here == null -> ClipFolders.save(context, ClipFolder(ClipFolders.NONE, name, saved.optInt("color"), forever))
            forever && !here.keepsForever -> ClipFolders.save(context, here.copy(keepsForever = true))
            else -> here
        }.id
    }

    /** Null for what could not have been a clip. The bytes of a picture go in [pictures]. */
    private fun read(item: JSONObject, folders: Map<Int, Int>, pictures: MutableMap<String, ByteArray>): ClipboardHistory.Entry? {
        val id = nextId()
        val clip = ClipboardHistory.Entry(
            id,
            text = item.optString("text"),
            pinned = true,
            createdAtMs = System.currentTimeMillis(),
            folder = folders[item.optInt("folder")] ?: ClipFolders.NONE,
            name = ClipboardHistory.cleanName(item.optString("name")),
            inBackup = true,
            lasts = item.optInt("lasts").takeIf { it in ClipboardHistory.DURATIONS } ?: ClipboardHistory.LIKE_OTHERS
        )
        if (!item.has("picture")) return clip.takeIf { ClipboardHistory.canKeep(it.text) }
        val picture = orNull { Base64.getDecoder().decode(item.optString("picture")) } ?: return null
        val fingerprint = item.optString("fingerprint")
        if (!picture.take(PNG_START.size).toByteArray().contentEquals(PNG_START) || !FINGERPRINT.matches(fingerprint)) return null
        val fileName = "clip_$id.png"
        pictures[fileName] = picture
        val code = item.optString("code").takeIf { it.isNotEmpty() && ENTRY_SEP !in it }
        return clip.copy(text = "", imageFileName = fileName, imageFingerprint = fingerprint, code = code)
    }
}
