package com.iannox.kibo.themes

import android.content.Context
import com.iannox.kibo.R
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.UiStyle

/** Themes to start from: what the user picks is a copy, to change as any of [OwnThemes]. */
internal object ReadyThemes {
    class Ready(private val name: Int, val colors: ThemeColors, val look: BoxLook, val shape: KeyShape? = null, private val behind: Scene? = null) {
        fun theme(context: Context) =
            OwnTheme(id = 0, context.getString(name), colors.background, colors.keys, colors.text, colors.accent, look = look, shape = shape)
                .run { if (behind == null) this else copy(scene = behind.number, veil = 10, keyOpacity = 65) }
    }

    private fun colors(background: Long, keys: Long, text: Long, accent: Long) =
        ThemeColors(background.toInt(), keys.toInt(), text.toInt(), accent.toInt())

    private val drops = KeyShape(radiusDp = 14, gapDp = 5, hasBorders = false)

    val all = listOf(
        Ready(
            R.string.ready_clear, colors(0xFFE3E6EE, 0xFFFFFFFF, 0xFF111114, 0xFF0A6AF0),
            BoxLook(UiStyle.GLASS, clearPct = 45, backdropPct = 60), drops
        ),
        Ready(
            R.string.ready_smoked, colors(0xFF17181C, 0xFF55575F, 0xFFFFFFFF, 0xFF0A6AF0),
            BoxLook(UiStyle.GLASS, clearPct = 55, backdropPct = 60), drops
        ),
        Ready(
            R.string.ready_sunset, colors(0xFF2A1633, 0xFF55304F, 0xFFFFEBDD, 0xFFFF8A5B),
            BoxLook(UiStyle.GLASS, second = 0xFFE0559A.toInt()), drops
        ),
        Ready(
            R.string.ready_lavender, colors(0xFFECE7F8, 0xFFFFFFFF, 0xFF2C2440, 0xFF7A5BD0),
            BoxLook(UiStyle.GLASS, frostPct = 80), drops
        ),
        Ready(
            R.string.ready_aurora, colors(0xFF07131F, 0xFF1B3140, 0xFFEAFBF6, 0xFF4CE0B3),
            BoxLook(UiStyle.GLASS, clearPct = 65, second = 0xFF8A6BFF.toInt()), drops, Scene.AURORA
        ),
        Ready(
            R.string.ready_lagoon, colors(0xFFDDF3F5, 0xFFFFFFFF, 0xFF0E2F38, 0xFF0B7A8C),
            BoxLook(UiStyle.GLASS, clearPct = 60, second = 0xFF3E8EDB.toInt()), drops, Scene.WAVES
        ),
        Ready(
            R.string.ready_soda, colors(0xFFFFEDE3, 0xFFFFFFFF, 0xFF43200F, 0xFFC8481A),
            BoxLook(UiStyle.MATERIAL, second = 0xFFE0559A.toInt()), KeyShape(radiusDp = 20, gapDp = 6, hasBorders = false), Scene.BUBBLES
        ),
        Ready(
            R.string.ready_neon, colors(0xFF0B0B14, 0xFF15151F, 0xFFF2F2FF, 0xFF22D3EE),
            BoxLook(UiStyle.OUTLINE, second = 0xFFFF3DBB.toInt())
        ),
        Ready(
            R.string.ready_terminal, colors(0xFF000000, 0xFF06140A, 0xFF8CFFA8, 0xFF39FF6A),
            BoxLook(UiStyle.OUTLINE, second = 0xFF1E9E4A.toInt()), KeyShape(radiusDp = 2, gapDp = 6, hasBorders = false)
        ),
        Ready(
            R.string.ready_typewriter, colors(0xFF3B332B, 0xFFF3EAD7, 0xFF2B241C, 0xFFB5452C),
            BoxLook(UiStyle.RAISED, depthDp = 5), KeyShape(radiusDp = 20, gapDp = 6, hasBorders = false)
        ),
        Ready(
            R.string.ready_retro, colors(0xFFC9C2B2, 0xFFEFE9DA, 0xFF33302A, 0xFFB84E1C),
            BoxLook(UiStyle.RAISED, depthDp = 4, second = 0xFF9A927F.toInt()), KeyShape(radiusDp = 5, gapDp = 4, hasBorders = false)
        ),
        Ready(R.string.ready_ocean, colors(0xFF0B2233, 0xFF16384F, 0xFFE3F4FF, 0xFF5CC8F2), BoxLook(UiStyle.RAISED)),
        Ready(
            R.string.ready_comic, colors(0xFFFFE066, 0xFFFFFFFF, 0xFF141414, 0xFFD62839),
            BoxLook(UiStyle.BLOCKS, depthDp = 4, second = 0xFF4CC9F0.toInt()), KeyShape(radiusDp = 6, gapDp = 6, hasBorders = false)
        ),
        Ready(
            R.string.ready_candy, colors(0xFFFFE3EE, 0xFFFFFFFF, 0xFF4A2238, 0xFFC93A75),
            BoxLook(UiStyle.BLOCKS, second = 0xFFA8E6CF.toInt()), KeyShape(radiusDp = 14, gapDp = 6, hasBorders = false)
        ),
        Ready(R.string.ready_forest, colors(0xFF14211A, 0xFF26382D, 0xFFE6F0E4, 0xFF8FCB9B), BoxLook(UiStyle.MATERIAL))
    )
}
