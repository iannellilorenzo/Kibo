package com.iannox.kibo.stickers

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.SendSticker
import com.iannox.kibo.panels.PanelHost
import java.io.IOException

private val mainThread by lazy { Handler(Looper.getMainLooper()) }

/** What [make] makes of [picture] off the main thread goes to [onDone]: null, once [button] has told so, if there was no room for it. */
internal fun <T : Any> PanelHost.makeSticker(button: View, picture: Bitmap, make: (Bitmap) -> T, onDone: (T?) -> Unit) = Thread {
    val made = try {
        make(picture)
    } catch (_: IOException) {
        null
    }
    mainThread.post {
        if (made == null && button.isAttachedToWindow) tooltip.flash(button, button.context.getString(R.string.drawing_not_saved), 2500L)
        onDone(made)
    }
}.start()

/** False, and why over [button], when the app refused it. */
internal fun PanelHost.sendSticker(button: View, name: String): Boolean = perform(SendSticker(name)).also {
    if (!it) tooltip.flash(button, button.context.getString(R.string.images_not_accepted), 2500L)
}
