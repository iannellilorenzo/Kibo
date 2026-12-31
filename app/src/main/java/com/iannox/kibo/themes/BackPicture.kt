package com.iannox.kibo.themes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.AnimatedImageDrawable
import com.iannox.kibo.stickers.design.MovingPicture

/** What can be behind the keys in the place of a plain color. Two that are equal look the same. */
internal sealed interface BackPicture {
    /** How it is while it stands still, null if it can not be read. */
    fun still(context: Context): Bitmap?

    fun moves(context: Context): Boolean

    /** For Android to play by itself, null where it can not. Not for the main thread. */
    fun steady(context: Context): AnimatedImageDrawable? = null

    /** For who draws each moment. Not for the main thread. */
    fun frames(context: Context): MovingPicture?
}

/** One of [ThemePhotos]. */
internal data class SavedPhoto(val number: Long) : BackPicture {
    override fun still(context: Context) = ThemePhotos.load(context, number)
    override fun moves(context: Context) = ThemePhotos.moves(context, number)
    override fun steady(context: Context) = ThemePhotos.loadMotion(context, number)
    override fun frames(context: Context) = ThemePhotos.loadFrames(context, number)
}
