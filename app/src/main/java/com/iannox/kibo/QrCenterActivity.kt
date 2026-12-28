package com.iannox.kibo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** Asks what goes in the middle of the QR codes, an emoji or a photo, over the app being written in. */
class QrCenterActivity : Activity() {
    private var picking = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Made anew after Android closed Kibo behind the picker, it is still waiting for the answer.
        picking = savedInstanceState?.getBoolean(PICKING) == true
        if (!picking) askEmoji(R.string.qr_center, {
            setNeutralButton(getString(R.string.qr_photo)) { _, _ ->
                picking = true
                pickMedia("image/*", REQ_PHOTO)
            }
            setOnDismissListener { if (!picking) finish() }
        }) { QrStyle.setCenter(this, it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(PICKING, picking)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val photo = data?.data
        ComingBack.to(Panel.QR_CODE)
        if (resultCode != RESULT_OK || photo == null) return finish()
        // The right to read the photo goes with this screen.
        Thread {
            val isRead = try {
                QrStyle.setCenter(this, photo)
                true
            } catch (_: Throwable) {
                false
            }
            runOnUiThread {
                if (!isRead) Toast.makeText(this, getString(R.string.photo_not_read), Toast.LENGTH_LONG).show()
                finish()
            }
        }.start()
    }

    private companion object {
        const val REQ_PHOTO = 1
        const val PICKING = "picking"
    }
}
