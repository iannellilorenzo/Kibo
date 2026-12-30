package com.iannox.kibo.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
import org.json.JSONObject

/**
 * The icons the user made of pictures, each with a number. Android has an app wear only those it was installed with, see
 * [AppIcon]: the one in use goes on a shortcut to Kibo on the home screen, and over the settings.
 */
internal object OwnIcon {
    private const val SHORTCUT = "own_icon"
    private const val TYPE = ".png"
    private const val BACK = "back"

    /** Of an adaptive icon, which is 108 dp wide but shows the middle 72: the rest is for the launcher to move it about. */
    private const val SIDE_PX = 432
    private const val SEEN_PX = 288f

    // Where the settings can read them before the phone is unlocked.
    private fun storage(context: Context) = context.createDeviceProtectedStorageContext().filesDir

    private fun folder(context: Context) = File(storage(context), "own_icons")

    private fun file(context: Context, icon: Long) = File(folder(context), "$icon$TYPE")

    /** The picture an icon was made of, and how it was put in it, to change it later. The first ones came without. */
    private fun original(context: Context, icon: Long) = File(folder(context), "$icon.original")

    private fun placing(context: Context, icon: Long) = File(folder(context), "$icon.placing")

    /** A [picture] on its way to be an icon; a finished one has no [back], and the color of its edges goes behind it. */
    class Design(val picture: Bitmap, val crop: IconCrop, val back: Int?)

    /** The first Kibo that had them kept just one, always in use. */
    fun moveOnlyOne(context: Context) {
        val only = File(storage(context), "own_icon.png")
        if (!only.exists()) return
        val icon = only.lastModified()
        folder(context).mkdirs()
        if (only.renameTo(file(context, icon))) ScreenSettings.setOwnIcon(context, icon)
    }

    /** As the user put them, then the new ones: of those the first made comes first. */
    fun all(context: Context): List<Long> {
        val order = ScreenSettings.getOwnIconOrder(context).withIndex().associate { (place, icon) -> icon to place }
        return folder(context).list().orEmpty().mapNotNull { it.removeSuffix(TYPE).toLongOrNull() }
            .sortedWith(compareBy({ order[it] ?: Int.MAX_VALUE }, { it }))
    }

    /** The one in use, which settings from another phone may have without its picture. */
    fun current(context: Context): Long? = ScreenSettings.getOwnIcon(context)?.takeIf { file(context, it).exists() }

    /** Null for none of them. */
    fun use(context: Context, icon: Long?) {
        ScreenSettings.setOwnIcon(context, icon)
        follow(context)
    }

    fun read(context: Context, icon: Long): ByteArray? = orNull { file(context, icon).readBytes() }

    /** The picture it was made of, and how it was put in it. */
    fun readDesign(context: Context, icon: Long): Pair<ByteArray, JSONObject>? = orNull {
        original(context, icon).takeIf { it.exists() }?.let { it.readBytes() to JSONObject(placing(context, icon).readText()) }
    }

    /** One that is not here yet, with its [design] if it has any. */
    fun restore(context: Context, icon: Long, picture: ByteArray, design: Pair<ByteArray, JSONObject>?) {
        try {
            if (design != null) {
                val (original, placing) = design
                original(context, icon).writeWhole { it.write(original) }
                placing(context, icon).writeWhole { it.write(placing.toString().toByteArray()) }
            }
            file(context, icon).writeWhole { it.write(picture) }
        } catch (e: IOException) {
            forget(context, icon)
            throw e
        }
    }

    /** What [icon] was made of or, failing that, the icon itself as it is. Not for the main thread. */
    fun design(context: Context, icon: Long): Design? {
        readDesign(context, icon)?.let { (original, placing) ->
            val picture = BitmapFactory.decodeByteArray(original, 0, original.size)
            val crop = picture?.let { IconCrop.read(placing, it.width, it.height) }
            if (crop != null) return Design(picture, crop, placing.optInt(BACK, Color.WHITE))
        }
        return bitmap(context, icon)?.let { Design(it, IconCrop(it.width, it.height, zoom = SIDE_PX / SEEN_PX), null) }
    }

    private fun shortcuts(context: Context): ShortcutManager = context.getSystemService(ShortcutManager::class.java)

    /** In the shape of the icons of this phone. */
    fun drawable(context: Context, icon: Long): Drawable? =
        bitmap(context, icon)?.let { AdaptiveIconDrawable(null, BitmapDrawable(context.resources, it)) }

    private fun bitmap(context: Context, icon: Long): Bitmap? = orNull { BitmapFactory.decodeFile(file(context, icon).path) }

    /** Adds one, or takes the place of [icon], and puts it in use; [isNewPicture] if it is not kept with it yet. Not for the main thread. */
    fun save(context: Context, picture: Bitmap, crop: IconCrop, back: Int, icon: Long?, isNewPicture: Boolean) {
        val made = Bitmap.createBitmap(SIDE_PX, SIDE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(made)
        canvas.drawColor(back)
        crop.draw(canvas, picture, SEEN_PX)
        val number = icon ?: System.currentTimeMillis()
        try {
            // Written again each time, it would lose a little each time.
            if (isNewPicture) write(original(context, number), picture, Bitmap.CompressFormat.WEBP_LOSSY, 90)
            placing(context, number).writeWhole { it.write(crop.write().put(BACK, back).toString().toByteArray()) }
            write(file(context, number), made, Bitmap.CompressFormat.PNG, 100)
        } catch (e: IOException) {
            if (icon == null) forget(context, number)
            throw e
        }
        use(context, number)
    }

    private fun write(file: File, picture: Bitmap, format: Bitmap.CompressFormat, quality: Int) = file.writeWhole {
        if (!picture.compress(format, quality, it)) throw IOException("Icon not written")
    }

    private fun forget(context: Context, icon: Long) =
        listOf(file(context, icon), original(context, icon), placing(context, icon)).forEach(File::delete)

    /** Adds another one like [icon] after it, to change it and still have this, and puts it in use. Not for the main thread. */
    fun duplicate(context: Context, icon: Long) {
        val number = System.currentTimeMillis()
        restore(context, number, file(context, icon).readBytes(), readDesign(context, icon))
        val others = all(context) - number
        ScreenSettings.setOwnIconOrder(context, others.flatMap { if (it == icon) listOf(it, number) else listOf(it) })
        use(context, number)
    }

    /** What is on the home screen can not be taken away from here: it goes back to the icon Kibo has among the apps. */
    fun delete(context: Context, icon: Long) {
        forget(context, icon)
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
