package com.iannox.kibo.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.media.writeWhole
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException

/**
 * The icons the user made of pictures, each with a number. Android has an app wear only those it was installed with, see
 * [AppIcon]: the one in use goes on a shortcut to Kibo on the home screen, and over the settings.
 */
internal object OwnIcon {
    private const val SHORTCUT = "own_icon"
    private const val TYPE = ".png"

    /** Of an adaptive icon, which is 108 dp wide but shows the middle 72: the rest is for the launcher to move it about. */
    private const val SIDE_PX = 432
    private const val SEEN_PX = 288f

    // Where the settings can read them before the phone is unlocked.
    private fun storage(context: Context) = context.createDeviceProtectedStorageContext().filesDir

    private fun folder(context: Context) = File(storage(context), "own_icons")

    private fun file(context: Context, icon: Long) = File(folder(context), "$icon$TYPE")

    /** The first Kibo that had them kept just one, always in use. */
    fun moveOnlyOne(context: Context) {
        val only = File(storage(context), "own_icon.png")
        if (!only.exists()) return
        val icon = only.lastModified()
        folder(context).mkdirs()
        if (only.renameTo(file(context, icon))) ScreenSettings.setOwnIcon(context, icon)
    }

    /** The first made comes first. */
    fun all(context: Context): List<Long> =
        folder(context).list().orEmpty().mapNotNull { it.removeSuffix(TYPE).toLongOrNull() }.sorted()

    /** The one in use, which settings from another phone may have without its picture. */
    fun current(context: Context): Long? = ScreenSettings.getOwnIcon(context)?.takeIf { file(context, it).exists() }

    /** Null for none of them. */
    fun use(context: Context, icon: Long?) {
        ScreenSettings.setOwnIcon(context, icon)
        follow(context)
    }

    fun read(context: Context, icon: Long): ByteArray? = orNull { file(context, icon).readBytes() }

    /** One that came with a backup. */
    fun restore(context: Context, icon: Long, picture: ByteArray) = file(context, icon).writeWhole { it.write(picture) }

    private fun shortcuts(context: Context): ShortcutManager = context.getSystemService(ShortcutManager::class.java)

    /** In the shape of the icons of this phone. */
    fun drawable(context: Context, icon: Long): Drawable? =
        bitmap(context, icon)?.let { AdaptiveIconDrawable(null, BitmapDrawable(context.resources, it)) }

    private fun bitmap(context: Context, icon: Long): Bitmap? = orNull { BitmapFactory.decodeFile(file(context, icon).path) }

    /** Adds one and puts it in use. Not for the main thread. */
    fun save(context: Context, picture: Bitmap, crop: IconCrop, back: Int) {
        val icon = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        canvas.drawColor(back)
        crop.draw(canvas, picture, SEEN_PX)
        val number = System.currentTimeMillis()
        file(context, number).writeWhole {
            if (!icon.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Icon not written")
        }
        use(context, number)
    }

    /** What is on the home screen can not be taken away from here: it goes back to the icon Kibo has among the apps. */
    fun delete(context: Context, icon: Long) {
        file(context, icon).delete()
        follow(context)
    }

    /** Has the launcher ask the user where to put it, if there is one that can. */
    fun putOnHome(context: Context): Boolean {
        val shortcuts = shortcuts(context)
        return shortcuts.isRequestPinShortcutSupported &&
            orNull { shortcuts.requestPinShortcut(shortcut(context, AppIcon.current(context)), null) } == true
    }

    fun isOnHome(context: Context): Boolean = orNull {
        shortcuts(context).getShortcuts(ShortcutManager.FLAG_MATCH_PINNED).any { it.id == SHORTCUT }
    } == true

    /**
     * Keeps the one on the home screen as it should be. It belongs to an icon of the manifest and would stop working with it:
     * while they change two are on, so the one that stays has to be [given][appIcon].
     */
    fun follow(context: Context, appIcon: AppIcon = AppIcon.current(context)) {
        if (isOnHome(context)) orNull { shortcuts(context).updateShortcuts(listOf(shortcut(context, appIcon))) }
    }

    private fun shortcut(context: Context, appIcon: AppIcon) = ShortcutInfo.Builder(context, SHORTCUT)
        .setActivity(appIcon.component(context))
        .setShortLabel(context.applicationInfo.loadLabel(context.packageManager))
        .setIcon(current(context)?.let { bitmap(context, it) }?.let(Icon::createWithAdaptiveBitmap) ?: Icon.createWithResource(context, appIcon.image))
        .setIntent(Intent(context, SettingsActivity::class.java).setAction(Intent.ACTION_MAIN))
        .build()
}
