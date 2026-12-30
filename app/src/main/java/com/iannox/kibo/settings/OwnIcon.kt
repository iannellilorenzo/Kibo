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
import com.iannox.kibo.ui.orNull
import java.io.File

/**
 * An icon the user made of a picture. Android has an app wear only those it was installed with, see [AppIcon]: this one goes
 * on a shortcut to Kibo on the home screen, and over the settings.
 */
internal object OwnIcon {
    private const val SHORTCUT = "own_icon"

    /** Of an adaptive icon, which is 108 dp wide but shows the middle 72: the rest is for the launcher to move it about. */
    private const val SIDE_PX = 432
    private const val SEEN_PX = 288f

    // Where the settings can read it before the phone is unlocked.
    private fun file(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "own_icon.png")

    private fun shortcuts(context: Context): ShortcutManager = context.getSystemService(ShortcutManager::class.java)

    /** In the shape of the icons of this phone, or null if there is none. */
    fun drawable(context: Context): Drawable? = bitmap(context)?.let { AdaptiveIconDrawable(null, BitmapDrawable(context.resources, it)) }

    private fun bitmap(context: Context): Bitmap? =
        file(context).takeIf(File::exists)?.let { orNull { BitmapFactory.decodeFile(it.path) } }

    /** Not for the main thread. */
    fun save(context: Context, picture: Bitmap, crop: IconCrop, back: Int) {
        val icon = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        canvas.drawColor(back)
        crop.draw(canvas, picture, SEEN_PX)
        file(context).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
        follow(context)
    }

    /** What is on the home screen can not be taken away from here: it goes back to the icon Kibo has among the apps. */
    fun delete(context: Context) {
        file(context).delete()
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
        .setIcon(bitmap(context)?.let(Icon::createWithAdaptiveBitmap) ?: Icon.createWithResource(context, appIcon.image))
        .setIntent(Intent(context, SettingsActivity::class.java).setAction(Intent.ACTION_MAIN))
        .build()
}
