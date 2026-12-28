package com.iannox.kibo.qr

import android.content.Context
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsArea

/** The [QrStyle] picked last. */
internal object QrSettings : SettingsArea() {
    private val KEY_QR_CENTER = kept("qr_center")

    val QR_INK = int("qr_ink", 0xFF000000.toInt(), group = null)
    val QR_PAPER = int("qr_paper", 0xFFFFFFFF.toInt(), group = null)
    val QR_ROUND = bool("qr_round", false, group = null)
    /** An emoji, the name of the photo's file, or nothing. */
    fun getQrCenter(context: Context): String = KiboPrefs.prefs(context).getString(KEY_QR_CENTER, null).orEmpty()
    fun setQrCenter(context: Context, center: String) = KiboPrefs.prefs(context).edit().putString(KEY_QR_CENTER, center).apply()
}
