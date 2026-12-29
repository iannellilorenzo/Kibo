package com.iannox.kibo.prefs

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Puts Kibo among the apps others share to or open files with, by these [aliases] of the manifest, or takes it away. */
internal fun Context.offerToOtherApps(isOffered: Boolean, vararg aliases: String) {
    val state = if (isOffered) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    // Their names in the manifest, which do not follow the application id.
    for (name in aliases) packageManager.setComponentEnabledSetting(ComponentName(this, "com.iannox.kibo.$name"), state, PackageManager.DONT_KILL_APP)
}
