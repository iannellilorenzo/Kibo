package com.iannox.kibo.pictures

import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup


/** The marks picked last on a [Retouch], and what becomes of one left halfway. */
internal object RetouchSettings : SettingsArea() {
    val RETOUCH_COLOR = int("retouch_color", 0xFFFF5252.toInt(), group = null)
    val RETOUCH_COVER = int("retouch_cover", 0xFF000000.toInt(), group = null)
    val RETOUCH_SIZE = int("retouch_size", 1, Retouch.SIZES.indices, group = null)

    const val DRAFTS_NEVER = 0
    const val DRAFTS_WITH_PICTURE = 1
    const val DRAFTS_UNTIL_DONE = 2

    /** Whether [RetouchDrafts] are kept, or leaving asks first; as long as the clip they are on has, or that clip as long as they do. */
    val RETOUCH_DRAFTS = int("retouch_drafts", DRAFTS_UNTIL_DONE, DRAFTS_NEVER..DRAFTS_UNTIL_DONE, SettingsGroup.CLIPBOARD)
}
