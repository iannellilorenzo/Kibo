package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.prefs.offerToOtherApps

internal object StickerSharing {
    /** Whether a picture can be shared to Kibo and a pack of stickers opened with it. */
    fun sync(context: Context) = context.offerToOtherApps(StickerSettings.STICKER_SHARE.get(context), "ShareStickers", "OpenStickers")
}
