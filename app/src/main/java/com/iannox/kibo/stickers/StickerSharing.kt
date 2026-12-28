package com.iannox.kibo.stickers

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

internal object StickerSharing {
    /** Puts Kibo among the apps a picture can be shared to and a pack of stickers opened with, or takes it away. */
    fun sync(context: Context) {
        val state = if (StickerSettings.STICKER_SHARE.get(context)) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        // Their names in the manifest, which do not follow the application id.
        for (name in listOf("ShareStickers", "OpenStickers")) context.packageManager.setComponentEnabledSetting(
            ComponentName(context, "com.iannox.kibo.$name"), state, PackageManager.DONT_KILL_APP
        )
    }
}
