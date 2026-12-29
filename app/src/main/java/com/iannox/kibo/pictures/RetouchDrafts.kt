package com.iannox.kibo.pictures

import android.content.Context
import com.iannox.kibo.stickers.design.float
import com.iannox.kibo.stickers.design.strokeIn
import com.iannox.kibo.stickers.design.toJson
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** What was being done on the pictures of the clipboard when their screen was left, each by the name of its picture's file. */
internal object RetouchDrafts {
    private const val JSON = ".json"
    private const val UNFINISHED = ".unfinished"

    private fun folder(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "retouch_drafts")
    private fun file(context: Context, picture: String) = File(folder(context), picture + JSON)

    /** The pictures that have one. */
    fun pictures(context: Context): Set<String> =
        folder(context).list().orEmpty().filter { it.endsWith(JSON) }.mapTo(HashSet()) { it.removeSuffix(JSON) }

    fun has(context: Context, picture: String) = file(context, picture).exists()

    /** False if it can not be written. */
    fun keep(context: Context, picture: String, retouch: Retouch): Boolean = orNull {
        val kept = file(context, picture)
        kept.parentFile?.mkdirs()
        // Whole or not at all, whenever Android closes Kibo.
        val unfinished = File(kept.path + UNFINISHED)
        unfinished.writeText(write(retouch).toString())
        if (!unfinished.renameTo(kept)) throw IOException("Not kept")
        true
    } ?: false

    /** Null without one, or if it can not be read. */
    fun read(context: Context, picture: String): Retouch? =
        file(context, picture).takeIf(File::exists)?.let { orNull { read(JSONObject(it.readText())) } }

    fun delete(context: Context, picture: String) {
        file(context, picture).delete()
    }

    /** The same picture is now in another file. */
    fun move(context: Context, from: String, to: String) {
        file(context, from).renameTo(file(context, to))
    }

    /** Deletes those whose picture is not among these. */
    fun keepOnly(context: Context, pictures: Set<String>) {
        for (picture in pictures(context)) if (picture !in pictures) delete(context, picture)
    }

    internal fun write(retouch: Retouch): JSONObject = JSONObject().put("width", retouch.width).put("height", retouch.height)
        .put("crop", retouch.crop.run { JSONObject().put("left", left).put("top", top).put("right", right).put("bottom", bottom) })
        .put("marks", JSONArray(retouch.marks.map(::write)))

    private fun write(mark: Retouch.Mark): JSONObject = when (mark) {
        is Retouch.Line -> JSONObject().put("stroke", mark.stroke.toJson())
        is Retouch.Cover -> JSONObject().put("cover", mark.color).put("x1", mark.x1).put("y1", mark.y1).put("x2", mark.x2).put("y2", mark.y2)
        is Retouch.Arrow -> JSONObject().put("arrow", mark.color).put("width", mark.width)
            .put("x1", mark.x1).put("y1", mark.y1).put("x2", mark.x2).put("y2", mark.y2)
        is Retouch.Words -> JSONObject().put("words", mark.text).put("x", mark.x).put("y", mark.y).put("size", mark.size).put("color", mark.color)
    }

    internal fun read(of: JSONObject) = Retouch(
        of.getInt("width"), of.getInt("height"),
        of.getJSONObject("crop").run { Retouch.Crop(float("left"), float("top"), float("right"), float("bottom")) },
        of.getJSONArray("marks").let { marks -> List(marks.length()) { readMark(marks.getJSONObject(it)) } }
    )

    private fun readMark(of: JSONObject): Retouch.Mark = when {
        of.has("stroke") -> Retouch.Line(strokeIn(of.getJSONObject("stroke")))
        of.has("cover") -> Retouch.Cover(of.float("x1"), of.float("y1"), of.float("x2"), of.float("y2"), of.getInt("cover"))
        of.has("arrow") -> Retouch.Arrow(of.float("x1"), of.float("y1"), of.float("x2"), of.float("y2"), of.getInt("arrow"), of.float("width"))
        else -> Retouch.Words(of.getString("words"), of.float("x"), of.float("y"), of.float("size"), of.getInt("color"))
    }
}
