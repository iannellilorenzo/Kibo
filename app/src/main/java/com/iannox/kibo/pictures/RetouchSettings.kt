package com.iannox.kibo.pictures

import com.iannox.kibo.prefs.SettingsArea


/** The marks picked last on a [Retouch]. */
internal object RetouchSettings : SettingsArea() {
    val RETOUCH_COLOR = int("retouch_color", 0xFFFF5252.toInt(), group = null)
    val RETOUCH_COVER = int("retouch_cover", 0xFF000000.toInt(), group = null)
    val RETOUCH_SIZE = int("retouch_size", 1, Retouch.SIZES.indices, group = null)
}
