package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.prefs.offerToOtherApps

internal object StickerSharing {
    /** Whether a picture or a sound can be shared to Kibo and a pack of stickers opened with it. */
    // Its type is written out: the setting it reads calls it back, and neither could be inferred.
    fun sync(context: Context): Unit = context.offerToOtherApps(StickerSettings.STICKER_SHARE.get(context), "ShareStickers", "ShareSounds", "OpenStickers")
}
