package com.iannox.kibo.pictures

import android.graphics.Bitmap

/** The light of each pixel of a picture, from 0 to 255, row by row. */
internal class Light(val width: Int, val height: Int, val pixels: ByteArray) {
    operator fun get(at: Int) = pixels[at].toInt() and 0xFF

    /** Half as large on each side: the grain of a photo goes away. */
    fun halved(): Light {
        val half = Light(width / 2, height / 2, ByteArray((width / 2) * (height / 2)))
        for (y in 0 until half.height) for (x in 0 until half.width) {
            val at = y * 2 * width + x * 2
            half.pixels[y * half.width + x] = ((this[at] + this[at + 1] + this[at + width] + this[at + width + 1]) / 4).toByte()
        }
        return half
    }

    companion object {
        fun of(picture: Bitmap): Light {
            val light = Light(picture.width, picture.height, ByteArray(picture.width * picture.height))
            val row = IntArray(picture.width)
            for (y in 0 until picture.height) {
                picture.getPixels(row, 0, row.size, 0, y, row.size, 1)
                for ((x, color) in row.withIndex()) {
                    val shown = ((color shr 16 and 0xFF) * 77 + (color shr 8 and 0xFF) * 150 + (color and 0xFF) * 29) shr 8
                    // Where it is see-through, as on white.
                    val alpha = color ushr 24
                    light.pixels[y * row.size + x] = ((shown * alpha + 255 * (255 - alpha)) / 255).toByte()
                }
            }
            return light
        }
    }
}
