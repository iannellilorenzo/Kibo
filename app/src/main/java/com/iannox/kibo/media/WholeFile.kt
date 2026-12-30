package com.iannox.kibo.media

import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Has the file only once all of it is written: with the phone full, one cut short would stay in its place. */
internal inline fun File.writeWhole(write: (OutputStream) -> Unit) {
    parentFile?.mkdirs()
    val unfinished = File(parentFile, "$name.new")
    try {
        unfinished.outputStream().use(write)
        if (!unfinished.renameTo(this)) throw IOException("Not kept")
    } finally {
        unfinished.delete()
    }
}
