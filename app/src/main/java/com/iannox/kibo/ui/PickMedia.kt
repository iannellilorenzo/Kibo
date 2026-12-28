package com.iannox.kibo.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.MediaStore

/** Of a [type] such as image or video, to be answered as [request]. */
internal fun Activity.pickMedia(type: String, request: Int) {
    val picker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Intent(MediaStore.ACTION_PICK_IMAGES)
    else Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
    @Suppress("DEPRECATION")
    startActivityForResult(picker.setType(type), request)
}
