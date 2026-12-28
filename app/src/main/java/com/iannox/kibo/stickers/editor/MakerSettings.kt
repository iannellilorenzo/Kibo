package com.iannox.kibo.stickers.editor

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.stickers.design.Brush
import com.iannox.kibo.stickers.design.Hues
import com.iannox.kibo.stickers.design.StickerDesign
import com.iannox.kibo.stickers.design.StickerLayer
import com.iannox.kibo.stickers.design.StickerMask
import com.iannox.kibo.stickers.design.StickerText
import com.iannox.kibo.stickers.design.Stroke

/** How a sticker is made, picked where it is: no page of settings to reset holds them. */
internal object MakerSettings : SettingsArea() {
    private val KEY_INK_EMOJI = kept("ink_emoji")

    val STICKER_BORDER_PCT = int("sticker_border_pct", 0, StickerDesign.BORDERS_PCT, group = null)
    val STICKER_BORDER_COLOR = int("sticker_border_color", 0xFFFFFFFF.toInt(), group = null)
    /** 0 for none. */
    val STICKER_BACKGROUND = int("sticker_background", 0, group = null)
    val DRAWING_COLOR = int("drawing_color", 0xFF000000.toInt(), group = null)
    val DRAWING_WIDTH_DP = int("drawing_width_dp", 8, 1..40, group = null)
    val DRAWING_BORDER = bool("drawing_border", true, group = null)
    val INK_COLOR = int("ink_color", 0xFFFF5252.toInt(), group = null)
    val INK_WIDTH_DP = int("ink_width_dp", 8, 2..40, group = null)
    val INK_BRUSH = int("ink_brush", 0, Brush.entries.indices, group = null)
    val INK_GAP_PCT = int("ink_gap_pct", 100, Stroke.GAPS_PCT, group = null)
    val INK_HUES = int("ink_hues", 0, Hues.entries.indices, group = null)
    fun getInkEmoji(context: Context): String = KiboPrefs.prefs(context).getString(KEY_INK_EMOJI, null) ?: Stroke.USUAL_EMOJI
    fun setInkEmoji(context: Context, emoji: String) = KiboPrefs.prefs(context).edit().putString(KEY_INK_EMOJI, emoji).apply()
    val RUB_WIDTH_DP = int("rub_width_dp", 24, 4..80, group = null)
    val RUB_SOFT_PCT = int("rub_soft_pct", 30, StickerMask.SOFT_PCT, group = null)
    val RUB_GLASS = bool("rub_glass", true, group = null)
    val CAPTION_SIZE_PCT = int("caption_size_pct", 100, StickerLayer.SIZES_PCT, group = null)
    val CAPTION_COLOR = int("caption_color", 0xFFFFFFFF.toInt(), group = null)
    val CAPTION_STYLE = int("caption_style", 0, StickerText.Style.entries.indices, group = null)
    /** 0 for the one that stands out the most. */
    val CAPTION_EDGE_COLOR = int("caption_edge_color", 0, group = null)
    val CAPTION_CAPS = bool("caption_caps", true, group = null)
    val CAPTION_FONT = int("caption_font", StickerText.MEME_FONT, group = null)
}
