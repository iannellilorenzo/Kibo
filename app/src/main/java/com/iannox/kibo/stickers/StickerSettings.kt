package com.iannox.kibo.stickers

import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.stickers.editor.DrawingSheet
import com.iannox.kibo.stickers.editor.StickerMakerActivity


/** What can be done with stickers. */
internal object StickerSettings : SettingsArea() {
    const val STICKERS_MOST_USED = 0
    const val STICKERS_LAST_USED = 1
    val STICKER_ORDER = int("sticker_order", STICKERS_MOST_USED, STICKERS_MOST_USED..STICKERS_LAST_USED, SettingsGroup.STICKERS)

    /** Whether a single picture picked for a sticker opens [StickerMakerActivity], to change it. */
    val STICKER_TEXT = bool("sticker_text", true, SettingsGroup.STICKERS)

    /** The same for many picked together, all changed in the same way. */
    val STICKER_MANY = bool("sticker_many", true, SettingsGroup.STICKERS)

    /** Whether other apps can share pictures to Kibo. */
    val STICKER_SHARE = bool("sticker_share", true, SettingsGroup.STICKERS) { context, _ -> StickerSharing.sync(context) }

    /** Whether [StickerProjects] are kept, to open a sticker again as it was being made. */
    val STICKER_PROJECTS = bool("sticker_projects", true, SettingsGroup.STICKERS)

    /** Whether the file of all the stickers has the [StickerTemplates] too, and those the photos and videos in them. Picked as it is saved. */
    val BACKUP_TEMPLATES = bool("backup_templates", true, group = null)
    val BACKUP_TEMPLATE_PHOTOS = bool("backup_template_photos", true, group = null)

    /** Whether a sticker with a sound is sent as the video that has it. */
    val STICKER_SOUND = bool("sticker_sound", true, SettingsGroup.STICKERS)

    const val LISTEN_NEVER = 0
    const val LISTEN_ASKED = 1
    const val LISTEN_AT_ONCE = 2
    /** Whether the sound of a sticker held in the panel can be heard there. */
    val STICKER_LISTEN = int("sticker_listen", LISTEN_ASKED, LISTEN_NEVER..LISTEN_AT_ONCE, SettingsGroup.STICKERS)

    /** How many of those left halfway are kept, as [StickerDrafts]: 0 to ask before leaving one. */
    val STICKER_DRAFTS = int("sticker_drafts", 3, 0..5, SettingsGroup.STICKERS)

    /** For how many seconds a sticker just deleted can come back, 0 for never. */
    val STICKER_UNDO_SECONDS = int("sticker_undo_seconds", 5, 0..10, SettingsGroup.STICKERS)

    /** Whether the panel tells of the stickers WhatsApp got since the user last took some from there. */
    val STICKER_NEWS = bool("sticker_news", true, SettingsGroup.STICKERS)

    /** Whether stickers can be drawn by hand, on a [DrawingSheet]. */
    val STICKER_DRAW = bool("sticker_draw", true, SettingsGroup.STICKERS)
}
