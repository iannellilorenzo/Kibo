package com.iannox.kibo.stickers.design

import org.json.JSONArray
import org.json.JSONObject

// How a stroke is kept in a file, with whatever it was drawn on.

internal fun Stroke.toJson(): JSONObject = JSONObject().put("color", color).put("width", width).put("brush", brush.name)
    .put("gapPct", tip.gapPct).put("hues", tip.hues.name).put("emoji", tip.emoji)
    .put("xs", JSONArray(xs.toFloatArray().toList())).put("ys", JSONArray(ys.toFloatArray().toList()))

internal fun strokeIn(json: JSONObject) = Stroke(json.getInt("color"), json.float("width"), Brush.valueOf(json.getString("brush")), tipIn(json)).apply {
    json.floats("xs").zip(json.floats("ys")) { x, y -> add(x, y) }
}

// Until 0.70.0 no brush had a tip to choose.
private fun tipIn(json: JSONObject) = if (!json.has("gapPct")) Stroke.Tip()
else Stroke.Tip(json.getInt("gapPct"), Hues.valueOf(json.getString("hues")), json.getString("emoji"))

internal fun JSONObject.float(name: String) = getDouble(name).toFloat()

internal fun JSONObject.floats(name: String) = getJSONArray(name).let { array -> FloatArray(array.length()) { array.getDouble(it).toFloat() } }
