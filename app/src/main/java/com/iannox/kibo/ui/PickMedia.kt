package com.iannox.kibo.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Of a [type] such as image or video, or of both if there is none, to be answered as [request]. */
internal fun Activity.pickMedia(type: String?, request: Int) {
    @Suppress("DEPRECATION")
    startActivityForResult(mediaPicker(type), request)
}

/** Up to [most] pictures at once: see [pickedMedia]. */
internal fun Activity.pickPictures(most: Int, request: Int) {
    val picker = mediaPicker("image/*")
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
    } else if (most > 1) {
        // It takes no 1.
        picker.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, minOf(most, MediaStore.getPickImagesMaxLimit()))
    }
    @Suppress("DEPRECATION")
    startActivityForResult(picker, request)
}

/** All that was picked, in the order it was. */
internal fun Intent.pickedMedia(): List<Uri> = clipData?.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } } ?: listOfNotNull(data)

internal fun mediaPicker(type: String?): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Intent(MediaStore.ACTION_PICK_IMAGES).setType(type)
    } else {
        Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type ?: "*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, type?.let { arrayOf(it) } ?: arrayOf("image/*", "video/*"))
    }
