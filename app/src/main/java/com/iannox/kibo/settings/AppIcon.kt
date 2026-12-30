package com.iannox.kibo.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.ui.ScreenSettings

/**
 * The icons Kibo can have among the apps, each an [alias] of the manifest. Which one is on is up to Android: the setting is
 * there for backups to carry, and [toSwitchTo] tells when the two disagree.
 */
internal enum class AppIcon(val alias: String, val label: String, val image: Int) {
    GLIDE_K("IconKibo", "Glide K", R.mipmap.icon_glide_k),
    SPROUT("IconSprout", "Kibo", R.mipmap.icon_sprout),
    PRIVATE_KEY("IconPrivateKey", "Private Key", R.mipmap.icon_private_key),
    THREE_KEYS("IconThreeKeys", "Three Keys", R.mipmap.icon_three_keys),
    SWOOSH_K("IconSwooshK", "Swoosh K", R.mipmap.icon_swoosh_k),
    BLOCKS_K("IconBlocksK", "Blocks K", R.mipmap.icon_blocks_k),
    AURORA_K("IconAuroraK", "Aurora K", R.mipmap.icon_aurora_k),
    RIBBON_K("IconRibbonK", "Ribbon K", R.mipmap.icon_ribbon_k),
    GLASS_K("IconGlassK", "Glass K", R.mipmap.icon_glass_k),
    BRONZE_K("IconBronzeK", "Bronze K", R.mipmap.icon_bronze_k),
    NEON_ORBIT("IconNeonOrbit", "Neon Orbit", R.mipmap.icon_neon_orbit),
    FORGE_K("IconForgeK", "Forge K", R.mipmap.icon_forge_k),
    VAULT_K("IconVaultK", "Vault K", R.mipmap.icon_vault_k),
    CIRCUIT_K("IconCircuitK", "Circuit K", R.mipmap.icon_circuit_k),
    PIXEL_K("IconPixelK", "Pixel K", R.mipmap.icon_pixel_k),
    CRAB("IconCrab", "Crab", R.mipmap.icon_crab),

    /** What [GLIDE_K] was before it became the [DEFAULT]: still on for those who had picked it, and offered to nobody. */
    OLD_GLIDE_K("IconGlideK", "Glide K", R.mipmap.icon_glide_k);

    /** The one to show it as. */
    val offered: AppIcon get() = if (this == OLD_GLIDE_K) GLIDE_K else this

    /** Android closes whatever was opened from an icon it no longer has: the settings start again from this one first. */
    fun use(activity: SettingsActivity) {
        ScreenSettings.setAppIcon(activity, alias)
        turn(activity, isOn = true)
        OwnIcon.follow(activity, this)
        activity.startAgainFrom(component(activity))
        for (other in entries) if (other != this) other.turn(activity, isOn = false)
    }

    private fun turn(context: Context, isOn: Boolean) {
        val state = when {
            isOn == (this == DEFAULT) -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            isOn -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(component(context), state, PackageManager.DONT_KILL_APP)
    }

    // Its name in the manifest, which does not follow the application id.
    fun component(context: Context) = ComponentName(context, "com.iannox.kibo.$alias")

    companion object {
        /** The only one the manifest has enabled. */
        val DEFAULT = GLIDE_K

        val choices = entries - OLD_GLIDE_K

        fun current(context: Context): AppIcon = entries.find {
            context.packageManager.getComponentEnabledSetting(it.component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: DEFAULT

        private fun wanted(context: Context) = entries.find { it.alias == ScreenSettings.getAppIcon(context) }

        /** For the backups of those who picked theirs before it was a setting. */
        fun noteDown(context: Context) {
            if (wanted(context) == null) ScreenSettings.setAppIcon(context, current(context).offered.alias)
        }

        /** The one a backup or the settings of before brought, if it is not on yet. */
        fun toSwitchTo(context: Context): AppIcon? = wanted(context)?.offered?.takeIf { it != current(context).offered }
    }
}
