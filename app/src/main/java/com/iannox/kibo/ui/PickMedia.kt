package com.iannox.kibo.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.MediaStore

/** Of a [type] such as image or video, or of both if there is none, to be answered as [request]. */
internal fun Activity.pickMedia(type: String?, request: Int) {
    val picker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Intent(MediaStore.ACTION_PICK_IMAGES).setType(type)
    } else {
        Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type ?: "*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, type?.let { arrayOf(it) } ?: arrayOf("image/*", "video/*"))
    }
    @Suppress("DEPRECATION")
    startActivityForResult(picker, request)
}
